package dev.hwei.google;

import dev.hwei.config.HweiProperties;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/** Gmail : recherche, lecture et envoi de mails texte. */
@Component
public class GmailClient {

    static final int MAX_RESULTS = 25;
    static final int MAX_BODY_CHARS = 12_000;
    /** Adresse simple : pas de nom affiché, pas de retour à la ligne (anti-injection d'en-têtes). */
    static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9.-]{1,253}\\.[A-Za-z]{2,63}$");

    private final GoogleApi api;
    private final String baseUrl;

    GmailClient(GoogleApi api, HweiProperties properties) {
        this.api = api;
        this.baseUrl = properties.google().gmailApiUrl();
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
        var uri = UriComponentsBuilder.fromUriString(baseUrl).path("/users/me/messages")
                .queryParam("q", query)
                .queryParam("maxResults", Math.clamp(max, 1, MAX_RESULTS))
                .encode().build().toUri();
        List<MailSummary> result = new ArrayList<>();
        for (JsonNode ref : api.get(uri).path("messages")) {
            result.add(summary(fetch(ref.path("id").asString(), "metadata")));
        }
        return result;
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
        if (!id.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("Identifiant de mail invalide");
        }
        var builder = UriComponentsBuilder.fromUriString(baseUrl).path("/users/me/messages/{id}")
                .queryParam("format", format);
        if ("metadata".equals(format)) {
            builder.queryParam("metadataHeaders", "From", "Subject", "Date");
        }
        return api.get(builder.encode().buildAndExpand(Map.of("id", id)).toUri());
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
            return html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ")
                    .replaceAll("(?s)<[^>]+>", " ")
                    .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                    .replaceAll("[ \\t]+", " ")
                    .replaceAll("\\s*\\n\\s*", "\n")
                    .strip();
        }
        return "";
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
