package dev.hwei.google;

import dev.hwei.config.HweiProperties;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Gmail : recherche, lecture et envoi de mails texte. */
@Component
public class GmailClient {

    private static final Logger log = LoggerFactory.getLogger(GmailClient.class);

    static final int MAX_RESULTS = 25;
    static final int MAX_BODY_CHARS = 12_000;
    /** Adresse simple : pas de nom affiché, pas de retour à la ligne (anti-injection d'en-têtes). */
    static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9.-]{1,253}\\.[A-Za-z]{2,63}$");

    private final GoogleApi api;
    private final JsonMapper json;
    private final String baseUrl;
    /** Adresse des lots : https://gmail.googleapis.com/batch/gmail/v1 pour l'API https://gmail.googleapis.com/gmail/v1. */
    private final URI batchUrl;

    GmailClient(GoogleApi api, JsonMapper json, HweiProperties properties) {
        this.api = api;
        this.json = json;
        this.baseUrl = properties.google().gmailApiUrl();
        URI base = URI.create(baseUrl);
        this.batchUrl = UriComponentsBuilder.fromUri(base).replacePath("/batch" + base.getRawPath())
                .replaceQuery(null).build(true).toUri();
    }

    public record MailSummary(String id, String threadId, String from, String subject, String date, String snippet,
                              boolean unread) {
    }

    public record Mail(MailSummary summary, String to, String messageIdHeader, String references, String body) {
    }

    public record OutgoingMail(List<String> to, String subject, String body, String inReplyTo, String references,
                               String threadId) {
    }

    public List<MailSummary> search(String query, int max) {
        // La requête passe en variable : ses accolades (« from:{a b} », le OU de Gmail) ne sont pas lues
        // comme un gabarit d'URI, et tous ses caractères spéciaux sont encodés.
        var uri = UriComponentsBuilder.fromUriString(baseUrl).path("/users/me/messages")
                .queryParam("q", "{q}")
                .queryParam("maxResults", Math.clamp(max, 1, MAX_RESULTS))
                .encode().buildAndExpand(Map.of("q", query)).toUri();
        List<String> ids = new ArrayList<>();
        for (JsonNode ref : api.get(uri).path("messages")) {
            ids.add(ref.path("id").asString());
        }
        // Les en-têtes de tous les mails arrivent en un seul appel ; un mail absent du lot est relu seul.
        Map<String, JsonNode> fetched = ids.size() > 1 ? fetchBatch(ids, "metadata") : Map.of();
        List<MailSummary> result = new ArrayList<>();
        for (String id : ids) {
            JsonNode message = fetched.get(id);
            result.add(summary(message != null ? message : fetch(id, "metadata")));
        }
        return result;
    }

    /**
     * Lit plusieurs mails en une seule requête (API batch de Google) au lieu d'un appel par mail.
     * Rend les mails reçus, par identifiant. Si Google refuse le lot lui-même (format non compris),
     * la carte est vide et chaque mail est relu seul, comme avant les lots.
     */
    private Map<String, JsonNode> fetchBatch(List<String> ids, String format) {
        String boundary = "hwei_" + UUID.randomUUID().toString().replace("-", "");
        var body = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            URI part = messageUri(ids.get(i), format);
            body.append("--").append(boundary).append("\r\n")
                    .append("Content-Type: application/http\r\n")
                    .append("Content-ID: <item").append(i).append(">\r\n\r\n")
                    .append("GET ").append(part.getRawPath()).append('?').append(part.getRawQuery())
                    .append(" HTTP/1.1\r\n\r\n");
        }
        body.append("--").append(boundary).append("--\r\n");
        GoogleApi.Raw response;
        try {
            response = api.postBatch(batchUrl, boundary, body.toString());
        } catch (GoogleApiException e) {
            // Jeton refusé, quota, panne ou Google injoignable : les appels un par un échoueraient pareil.
            int status = e.status();
            if (status < 400 || status >= 500 || status == 401 || status == 403 || status == 429) {
                throw e;
            }
            log.warn("Lot Gmail refusé ({}) : lecture des mails un par un", status);
            return Map.of();
        }
        return parseBatch(response.contentType(), response.body(), Set.copyOf(ids), json);
    }

    /**
     * Découpe la réponse d'un lot : chaque partie contient une réponse HTTP (statut, en-têtes, ligne vide, JSON).
     * Seules les parties en 200 dont l'identifiant a été demandé sont gardées ; les autres seront relues seules.
     */
    static Map<String, JsonNode> parseBatch(MediaType contentType, String body, Set<String> wanted, JsonMapper json) {
        String boundary = contentType == null ? null : contentType.getParameter("boundary");
        if (boundary == null || boundary.isBlank()) {
            log.warn("Réponse de lot Gmail sans limite entre les parties : lecture des mails un par un");
            return Map.of();
        }
        if (boundary.length() > 1 && boundary.startsWith("\"") && boundary.endsWith("\"")) {
            boundary = boundary.substring(1, boundary.length() - 1);
        }
        Map<String, JsonNode> found = new HashMap<>();
        for (String part : body.replace("\r\n", "\n").split(Pattern.quote("--" + boundary))) {
            int partHeadersEnd = part.indexOf("\n\n");
            if (partHeadersEnd < 0) {
                continue;
            }
            String http = part.substring(partHeadersEnd + 2);
            int statusEnd = http.indexOf('\n');
            int headersEnd = http.indexOf("\n\n");
            if (!http.startsWith("HTTP/") || statusEnd < 0 || headersEnd < 0) {
                continue;
            }
            String[] status = http.substring(0, statusEnd).split(" ");
            if (status.length < 2 || !status[1].equals("200")) {
                continue;
            }
            try {
                JsonNode message = json.readTree(http.substring(headersEnd + 2).strip());
                String id = message.path("id").asString("");
                if (wanted.contains(id)) {
                    found.put(id, message);
                }
            } catch (JacksonException e) {
                // Partie illisible : le mail sera relu seul.
            }
        }
        return found;
    }

    public Mail read(String id) {
        JsonNode message = fetch(id, "full");
        JsonNode payload = message.path("payload");
        return new Mail(summary(message), header(payload, "To"), header(payload, "Message-ID"),
                header(payload, "References"), truncate(extractText(payload)));
    }

    public String send(OutgoingMail mail) {
        String raw = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(toMime(mail).getBytes(StandardCharsets.UTF_8));
        var body = new LinkedHashMap<String, Object>();
        body.put("raw", raw);
        if (mail.threadId() != null) {
            body.put("threadId", mail.threadId());
        }
        var uri = UriComponentsBuilder.fromUriString(baseUrl).path("/users/me/messages/send").build().toUri();
        return api.post(uri, body).path("id").asString("");
    }

    /** Message RFC 5322 en texte brut, sujet encodé (RFC 2047) et corps en Base64. */
    static String toMime(OutgoingMail mail) {
        if (mail.to().isEmpty()) {
            throw new IllegalArgumentException("Au moins un destinataire est requis");
        }
        for (String address : mail.to()) {
            if (!EMAIL.matcher(address).matches()) {
                throw new IllegalArgumentException("Adresse invalide : " + address);
            }
        }
        var mime = new StringBuilder();
        mime.append("To: ").append(String.join(", ", mail.to())).append("\r\n");
        mime.append("Subject: ").append(encodeHeader(mail.subject())).append("\r\n");
        if (mail.inReplyTo() != null) {
            mime.append("In-Reply-To: ").append(singleLine(mail.inReplyTo())).append("\r\n");
            String refs = mail.references() == null ? mail.inReplyTo() : mail.references() + " " + mail.inReplyTo();
            mime.append("References: ").append(singleLine(refs)).append("\r\n");
        }
        mime.append("MIME-Version: 1.0\r\n");
        mime.append("Content-Type: text/plain; charset=UTF-8\r\n");
        mime.append("Content-Transfer-Encoding: base64\r\n\r\n");
        mime.append(Base64.getMimeEncoder().encodeToString(mail.body().getBytes(StandardCharsets.UTF_8)));
        mime.append("\r\n");
        return mime.toString();
    }

    private static String encodeHeader(String value) {
        String clean = singleLine(value);
        boolean ascii = clean.chars().allMatch(c -> c >= 0x20 && c < 0x7f);
        return ascii ? clean
                : "=?UTF-8?B?" + Base64.getEncoder().encodeToString(clean.getBytes(StandardCharsets.UTF_8)) + "?=";
    }

    /** Supprime tout retour à la ligne : impossible d'injecter un en-tête supplémentaire. */
    private static String singleLine(String value) {
        return value == null ? "" : value.replaceAll("[\\r\\n]+", " ").strip();
    }

    private JsonNode fetch(String id, String format) {
        return api.get(messageUri(id, format));
    }

    private URI messageUri(String id, String format) {
        if (!id.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("Identifiant de mail invalide");
        }
        var builder = UriComponentsBuilder.fromUriString(baseUrl).path("/users/me/messages/{id}")
                .queryParam("format", format);
        if ("metadata".equals(format)) {
            builder.queryParam("metadataHeaders", "From", "Subject", "Date");
        }
        return builder.encode().buildAndExpand(Map.of("id", id)).toUri();
    }

    private static MailSummary summary(JsonNode message) {
        JsonNode payload = message.path("payload");
        boolean unread = false;
        for (JsonNode label : message.path("labelIds")) {
            unread |= "UNREAD".equals(label.asString());
        }
        return new MailSummary(message.path("id").asString(""), message.path("threadId").asString(""),
                header(payload, "From"), header(payload, "Subject"), header(payload, "Date"),
                message.path("snippet").asString(""), unread);
    }

    private static String header(JsonNode payload, String name) {
        for (JsonNode header : payload.path("headers")) {
            if (name.equalsIgnoreCase(header.path("name").asString())) {
                return header.path("value").asString(null);
            }
        }
        return null;
    }

    /** Premier contenu text/plain trouvé ; à défaut, le HTML débarrassé de ses balises. */
    static String extractText(JsonNode part) {
        String plain = findPart(part, "text/plain");
        if (plain != null) {
            return plain;
        }
        String html = findPart(part, "text/html");
        if (html != null) {
            return stripTags(html)
                    // « &amp; » en dernier : sinon « &amp;lt; » (le texte « &lt; ») serait décodé deux fois en « < ».
                    .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
                    .replaceAll("[ \\t]+", " ")
                    .replaceAll("\\s*\\n\\s*", "\n")
                    .strip();
        }
        return "";
    }

    /**
     * Retire les balises (chacune remplacée par une espace) et les blocs script et style, en un seul passage.
     * Les regex d'avant ({@code <[^>]+>}, {@code <(script|style)[^>]*>.*?</\1>}) reprenaient la lecture à chaque
     * « < » sans fermeture : un mail fait de « < » ou de « <script> » répétés coûtait un temps quadratique
     * (80 000 « < » : 10 s ; un mail de 1 Mo : des dizaines de minutes de calcul).
     */
    static String stripTags(String html) {
        StringBuilder out = new StringBuilder(html.length());
        // Fermetures qu'on sait absentes de la suite : on ne les recherche pas une seconde fois (temps linéaire).
        boolean noScriptEnd = false;
        boolean noStyleEnd = false;
        int i = 0;
        while (i < html.length()) {
            int open = html.indexOf('<', i);
            if (open < 0) {
                out.append(html, i, html.length());
                break;
            }
            out.append(html, i, open);
            String block = html.regionMatches(true, open, "<script", 0, 7) ? "</script"
                    : html.regionMatches(true, open, "<style", 0, 6) ? "</style" : null;
            int close = html.indexOf('>', open + 1);
            if (close < 0) {
                // Plus aucune balise fermée plus loin : le reste est du texte (comme la regex d'avant).
                out.append(html, open, html.length());
                break;
            }
            if (close == open + 1) {
                out.append('<'); // « <> » n'est pas une balise
                i = open + 1;
                continue;
            }
            out.append(' ');
            i = close + 1;
            boolean script = "</script".equals(block);
            if (block != null && !(script ? noScriptEnd : noStyleEnd)) {
                int end = indexOfIgnoreCase(html, block, i);
                int endClose = end < 0 ? -1 : html.indexOf('>', end);
                if (endClose < 0) {
                    // Bloc jamais fermé : seule sa balise ouvrante est retirée, comme avec la regex d'avant.
                    if (script) {
                        noScriptEnd = true;
                    } else {
                        noStyleEnd = true;
                    }
                } else {
                    i = endClose + 1;
                }
            }
        }
        return out.toString();
    }

    private static int indexOfIgnoreCase(String text, String needle, int from) {
        for (int at = text.indexOf('<', from); at >= 0; at = text.indexOf('<', at + 1)) {
            if (text.regionMatches(true, at, needle, 0, needle.length())) {
                return at;
            }
        }
        return -1;
    }

    private static String findPart(JsonNode part, String mimeType) {
        if (mimeType.equalsIgnoreCase(part.path("mimeType").asString(""))) {
            String data = part.path("body").path("data").asString(null);
            if (data != null) {
                return new String(Base64.getUrlDecoder().decode(data), StandardCharsets.UTF_8);
            }
        }
        for (JsonNode child : part.path("parts")) {
            String found = findPart(child, mimeType);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static String truncate(String body) {
        return body.length() <= MAX_BODY_CHARS ? body : body.substring(0, MAX_BODY_CHARS) + "\n[… mail tronqué]";
    }
}
