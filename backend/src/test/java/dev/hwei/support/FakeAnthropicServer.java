package dev.hwei.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Faux serveur de l'API Messages : renvoie des réponses préparées à l'avance et garde les requêtes reçues.
 * Permet de tester la vraie boucle d'agent (SDK compris) sans appel payant.
 */
public final class FakeAnthropicServer implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final Deque<String> responses = new ConcurrentLinkedDeque<>();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();

    public FakeAnthropicServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/v1/messages", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            requests.add(JSON.readTree(new String(body, StandardCharsets.UTF_8)));
            String response = responses.pollFirst();
            int status = 200;
            if (response == null) {
                status = 500;
                response = "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"plus de réponse préparée\"}}";
            }
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void reset() {
        responses.clear();
        requests.clear();
    }

    public List<JsonNode> requests() {
        return new ArrayList<>(requests);
    }

    public FakeAnthropicServer replyText(String text) {
        responses.add(message(List.of(Map.of("type", "text", "text", text)), "end_turn"));
        return this;
    }

    public FakeAnthropicServer replyToolUse(String id, String tool, Map<String, Object> input) {
        responses.add(message(List.of(
                Map.of("type", "text", "text", "Je regarde."),
                Map.of("type", "tool_use", "id", id, "name", tool, "input", input)), "tool_use"));
        return this;
    }

    public FakeAnthropicServer replyRefusal() {
        responses.add(message(List.of(), "refusal"));
        return this;
    }

    private static String message(List<Map<String, Object>> content, String stopReason) {
        return JSON.writeValueAsString(Map.of(
                "id", "msg_test",
                "type", "message",
                "role", "assistant",
                "model", "claude-opus-5-5",
                "content", content,
                "stop_reason", stopReason,
                "usage", Map.of("input_tokens", 1000, "output_tokens", 200,
                        "cache_read_input_tokens", 0, "cache_creation_input_tokens", 0)));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
