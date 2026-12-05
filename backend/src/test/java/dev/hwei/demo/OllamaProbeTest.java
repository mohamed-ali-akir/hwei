package dev.hwei.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import dev.hwei.config.HweiProperties;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OllamaProbeTest {

    HttpServer server;
    final AtomicReference<String> tags = new AtomicReference<>("{\"models\":[]}");

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/tags", exchange -> {
            byte[] body = tags.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private OllamaProbe probe(String baseUrl) {
        var config = new HweiProperties.Ai.Ollama(baseUrl, "qwen3.5:4b", 8192, false, "2m");
        return new OllamaProbe(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC), config);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void ollamaEstPretQuandLeModeleEstInstalle() {
        tags.set("{\"models\":[{\"name\":\"llama3:8b\"},{\"name\":\"qwen3.5:4b\"}]}");

        assertThat(probe(baseUrl()).ready()).isTrue();
    }

    @Test
    void sansLeModeleLesReponsesSontSimulees() {
        tags.set("{\"models\":[{\"name\":\"llama3:8b\"}]}");

        assertThat(probe(baseUrl()).ready()).isFalse();
    }

    @Test
    void ollamaInjoignableOuIllisibleDonneDesReponsesSimulees() {
        assertThat(probe("http://127.0.0.1:9").ready()).isFalse();

        tags.set("pas du json");
        assertThat(probe(baseUrl()).ready()).isFalse();
    }

    @Test
    void leResultatEstGardeQuelquesSecondes() {
        tags.set("{\"models\":[{\"name\":\"qwen3.5:4b\"}]}");
        OllamaProbe probe = probe(baseUrl());
        assertThat(probe.ready()).isTrue();

        tags.set("{\"models\":[]}");

        assertThat(probe.ready()).as("horloge figée : pas de nouvelle vérification").isTrue();
    }
}
