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

/** Faux serveur Ollama ({@code /api/chat}) : réponses préparées à l'avance, requêtes conservées. */
public final class FakeOllamaServer implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final Deque<String[]> responses = new ConcurrentLinkedDeque<>();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();

    public FakeOllamaServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/api/chat", exchange -> {
            requests.add(JSON.readTree(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            String[] prepared = responses.pollFirst();
            if (prepared == null) {
                prepared = new String[] {"500", "{\"error\":\"plus de réponse préparée\"}"};
            }
            byte[] bytes = prepared[1].getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(Integer.parseInt(prepared[0]), bytes.length);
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

    public FakeOllamaServer replyText(String text) {
        return reply(Map.of("role", "assistant", "content", text), "stop");
    }

    /** Arguments en objet JSON, comme le renvoie Ollama. */
    public FakeOllamaServer replyToolCall(String tool, Map<String, Object> arguments) {
        return reply(Map.of("role", "assistant", "content", "",
                "tool_calls", List.of(Map.of("function", Map.of("name", tool, "arguments", arguments)))), "stop");
    }

    /** Certains modèles renvoient les arguments dans une chaîne JSON. */
    public FakeOllamaServer replyToolCallWithStringArguments(String tool, String arguments) {
        return reply(Map.of("role", "assistant", "content", "",
                "tool_calls", List.of(Map.of("function", Map.of("name", tool, "arguments", arguments)))), "stop");
    }

    public FakeOllamaServer replyError(int status, String body) {
        responses.add(new String[] {String.valueOf(status), body});
        return this;
    }

    private FakeOllamaServer reply(Map<String, Object> message, String doneReason) {
        responses.add(new String[] {"200", JSON.writeValueAsString(Map.of(
                "model", "qwen3:8b", "message", message, "done", true, "done_reason", doneReason,
                "prompt_eval_count", 300, "eval_count", 40))});
        return this;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
