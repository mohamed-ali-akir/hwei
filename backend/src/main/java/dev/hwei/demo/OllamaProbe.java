package dev.hwei.demo;

import dev.hwei.config.HweiProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Ollama est-il joignable, avec le modèle configuré installé ? Le résultat est gardé quelques secondes
 * pour ne pas interroger Ollama à chaque message.
 */
class OllamaProbe {

    static final Duration TTL = Duration.ofSeconds(30);
    static final Duration TIMEOUT = Duration.ofSeconds(2);
    private static final Logger log = LoggerFactory.getLogger(OllamaProbe.class);

    private final HttpClient http;
    private final JsonMapper json;
    private final Clock clock;
    private final URI tagsUri;
    private final String model;
    private Instant checkedAt;
    private boolean ready;

    OllamaProbe(HttpClient http, JsonMapper json, Clock clock, HweiProperties.Ai.Ollama config) {
        this.http = http;
        this.json = json;
        this.clock = clock;
        this.tagsUri = URI.create(config.baseUrl().replaceAll("/+$", "") + "/api/tags");
        this.model = config.model();
    }

    synchronized boolean ready() {
        Instant now = clock.instant();
        if (checkedAt == null || !now.isBefore(checkedAt.plus(TTL))) {
            boolean current = check();
            if (checkedAt == null || current != ready) {
                if (current) {
                    log.info("Démo : Ollama répond avec le modèle {}, les réponses viennent de l'IA locale", model);
                } else {
                    log.info("Démo : Ollama (ou le modèle {}) est indisponible, les réponses sont simulées", model);
                }
            }
            ready = current;
            checkedAt = now;
        }
        return ready;
    }

    private boolean check() {
        try {
            HttpRequest request = HttpRequest.newBuilder(tagsUri).timeout(TIMEOUT).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return false;
            }
            for (JsonNode installed : json.readTree(response.body()).path("models")) {
                String name = installed.path("name").asString("");
                if (name.equals(model) || name.equals(model + ":latest")) {
                    return true;
                }
            }
            return false;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (RuntimeException e) {
            // Réponse illisible : on considère Ollama comme indisponible.
            return false;
        }
    }
}
