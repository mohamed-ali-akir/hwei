package dev.hwei.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/** Faux serveurs OAuth, Agenda et Gmail de Google, pour tester l'intégration sans compte réel. */
public final class FakeGoogleServer implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Request(String method, String path, String query, String authorization, String body) {

        public Map<String, String> form() {
            var values = new LinkedHashMap<String, String>();
            for (String pair : body.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2) {
                    values.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                            URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
                }
            }
            return values;
        }
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger tokenCounter = new AtomicInteger();
    public volatile boolean refreshRevoked;
    public volatile int unauthorizedResponsesLeft;
    /** Nombre de réponses 503 à renvoyer sur l'API (erreur passagère de Google). */
    public volatile int unavailableResponsesLeft;
    /** L'API répond 200 avec une page HTML (portail captif, proxy, panne de Google) au lieu de JSON. */
    public volatile boolean htmlInsteadOfJson;
    public volatile String eventsJson = "{\"items\":[]}";
    public final Map<String, String> messages = new LinkedHashMap<>();
    /** L'adresse des lots répond 400, comme Google devant un lot qu'il ne comprend pas. */
    public volatile boolean batchRejected;
    /** Mails dont la partie du lot répond 429 (Google limite parfois une partie d'un lot). */
    public final Set<String> throttledInBatch = ConcurrentHashMap.newKeySet();

    public FakeGoogleServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    public void reset() {
        requests.clear();
        refreshRevoked = false;
        unauthorizedResponsesLeft = 0;
        unavailableResponsesLeft = 0;
        htmlInsteadOfJson = false;
        eventsJson = "{\"items\":[]}";
        messages.clear();
        batchRejected = false;
        throttledInBatch.clear();
    }

    /** Ajoute un mail texte simple, renvoyé par la liste et par la lecture. */
    public void addMail(String id, String from, String subject, String body) {
        String data = Base64.getUrlEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8));
        messages.put(id, JSON.writeValueAsString(Map.of(
                "id", id, "threadId", "thread-" + id, "labelIds", List.of("UNREAD", "INBOX"), "snippet", body,
                "payload", Map.of("mimeType", "text/plain",
                        "headers", List.of(Map.of("name", "From", "value", from),
                                Map.of("name", "Subject", "value", subject),
                                Map.of("name", "Date", "value", "Mon, 19 Oct 2026 09:00:00 +0200"),
                                Map.of("name", "Message-ID", "value", "<" + id + "@mail.example>")),
                        "body", Map.of("data", data)))));
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        requests.add(new Request(method, path, exchange.getRequestURI().getRawQuery(),
                exchange.getRequestHeaders().getFirst("Authorization"), body));

        if (path.equals("/token")) {
            var request = requests.getLast().form();
            if ("refresh_token".equals(request.get("grant_type")) && refreshRevoked) {
                respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
                return;
            }
            String idPayload = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString("{\"email\":\"etudiant@gmail.com\"}".getBytes(StandardCharsets.UTF_8));
            var tokens = new LinkedHashMap<String, Object>();
            tokens.put("access_token", "access-" + tokenCounter.incrementAndGet());
            tokens.put("expires_in", 3600);
            tokens.put("scope", "openid email");
            if ("authorization_code".equals(request.get("grant_type"))) {
                tokens.put("refresh_token", "refresh-secret");
                tokens.put("id_token", "eyJhbGciOiJub25lIn0." + idPayload + ".sig");
            }
            respond(exchange, 200, JSON.writeValueAsString(tokens));
            return;
        }
        if (path.equals("/revoke")) {
            respond(exchange, 200, "");
            return;
        }
        if (unavailableResponsesLeft > 0) {
            unavailableResponsesLeft--;
            respond(exchange, 503, "{\"error\":{\"code\":503}}");
            return;
        }
        if (htmlInsteadOfJson) {
            respond(exchange, 200, "text/html; charset=UTF-8", "<html><body>Service momentanément indisponible</body></html>");
            return;
        }
        if (unauthorizedResponsesLeft > 0) {
            unauthorizedResponsesLeft--;
            respond(exchange, 401, "{\"error\":{\"code\":401}}");
            return;
        }
        if (path.equals("/calendar/v3/calendars/primary/events")) {
            if (method.equals("GET")) {
                respond(exchange, 200, eventsJson);
            } else {
                respond(exchange, 200, "{\"id\":\"evt-new\",\"summary\":\"créé\",\"htmlLink\":\"https://calendar/evt-new\","
                        + "\"start\":{\"dateTime\":\"2026-10-21T18:00:00+02:00\"},"
                        + "\"end\":{\"dateTime\":\"2026-10-21T19:00:00+02:00\"}}");
            }
            return;
        }
        if (path.startsWith("/calendar/v3/calendars/primary/events/") && method.equals("GET")) {
            // Lecture d'un événement : celui de la liste (eventsJson) qui porte cet identifiant.
            String id = path.substring("/calendar/v3/calendars/primary/events/".length());
            for (var item : JSON.readTree(eventsJson).path("items")) {
                if (id.equals(item.path("id").asString(""))) {
                    respond(exchange, 200, JSON.writeValueAsString(item));
                    return;
                }
            }
            respond(exchange, 404, "{\"error\":{\"code\":404}}");
            return;
        }
        if (path.startsWith("/calendar/v3/calendars/primary/events/") && method.equals("DELETE")) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }
        if (path.equals("/batch/gmail/v1") && method.equals("POST")) {
            if (batchRejected) {
                respond(exchange, 400, "{\"error\":{\"code\":400}}");
                return;
            }
            batch(exchange, body);
            return;
        }
        if (path.equals("/gmail/v1/users/me/messages")) {
            var refs = messages.keySet().stream().map(id -> Map.of("id", id, "threadId", "thread-" + id)).toList();
            respond(exchange, 200, JSON.writeValueAsString(Map.of("messages", refs)));
            return;
        }
        if (path.equals("/gmail/v1/users/me/messages/send")) {
            respond(exchange, 200, "{\"id\":\"sent-1\"}");
            return;
        }
        if (path.startsWith("/gmail/v1/users/me/messages/")) {
            String id = path.substring("/gmail/v1/users/me/messages/".length());
            String message = messages.get(id);
            respond(exchange, message == null ? 404 : 200, message == null ? "{}" : message);
            return;
        }
        respond(exchange, 404, "{}");
    }

    /**
     * Lot Gmail au format de Google : une partie application/http par requête GET, et une réponse
     * multipart/mixed avec une autre limite, chaque partie portant une réponse HTTP complète.
     */
    private void batch(HttpExchange exchange, String body) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        Matcher boundary = Pattern.compile("boundary=\"?([^\";]+)\"?").matcher(contentType == null ? "" : contentType);
        if (contentType == null || !contentType.startsWith("multipart/mixed") || !boundary.find()) {
            respond(exchange, 400, "{\"error\":{\"code\":400}}");
            return;
        }
        // Comme Google : les parties sont découpées sur la limite annoncée dans l'en-tête, pas devinées.
        String delimiter = "--" + boundary.group(1);
        String closing = delimiter + "--";
        if (!body.startsWith(delimiter + "\r\n") || !body.stripTrailing().endsWith(closing)) {
            respond(exchange, 400, "{\"error\":{\"code\":400}}");
            return;
        }
        String[] parts = body.substring(0, body.lastIndexOf(closing)).split(Pattern.quote(delimiter + "\r\n"));
        Pattern get = Pattern.compile("(?m)^GET /gmail/v1/users/me/messages/([A-Za-z0-9_-]+)\\?\\S* HTTP/1\\.1\\r?$");
        var response = new StringBuilder();
        int index = 0;
        for (String part : parts) {
            Matcher request = get.matcher(part);
            if (!request.find()) {
                continue;
            }
            String id = request.group(1);
            String message = messages.get(id);
            String status = throttledInBatch.contains(id) ? "429 Too Many Requests"
                    : message == null ? "404 Not Found" : "200 OK";
            response.append("--batch_reponse\r\n")
                    .append("Content-Type: application/http\r\n")
                    .append("Content-ID: <response-item").append(index++).append(">\r\n\r\n")
                    .append("HTTP/1.1 ").append(status).append("\r\n")
                    .append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    .append(status.startsWith("200") ? message : "{\"error\":{}}").append("\r\n");
        }
        response.append("--batch_reponse--\r\n");
        byte[] bytes = response.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "multipart/mixed; boundary=batch_reponse");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        respond(exchange, status, "application/json", body);
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
