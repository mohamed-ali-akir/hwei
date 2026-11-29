package dev.hwei.google;

import dev.hwei.common.Logs;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appels authentifiés aux API Google. Si le jeton d'accès est refusé (401), il est rafraîchi
 * puis la requête est rejouée une seule fois.
 */
@Component
public class GoogleApi {

    private static final Logger log = LoggerFactory.getLogger(GoogleApi.class);

    private final RestClient http;
    private final GoogleAuthService auth;
    private final JsonMapper json;

    GoogleApi(RestClient googleRestClient, GoogleAuthService auth, JsonMapper json) {
        this.http = googleRestClient;
        this.auth = auth;
        this.json = json;
    }

    public JsonNode get(URI uri) {
        return execute(token -> http.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve().body(String.class), true);
    }

    public JsonNode post(URI uri, Object body) {
        return execute(token -> http.post().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).body(json.writeValueAsString(body))
                .retrieve().body(String.class));
    }

    public void delete(URI uri) {
        execute(token -> {
            http.delete().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).retrieve().toBodilessEntity();
            return null;
        });
    }

    private JsonNode execute(Function<String, String> call) {
        return execute(call, false);
    }

    /**
     * @param idempotent la requête peut être rejouée sans effet de bord (lecture) : elle est retentée après une
     *                   erreur passagère de Google (429, 5xx). Un envoi de mail ne l'est jamais, pour ne pas partir deux fois.
     */
    private JsonNode execute(Function<String, String> call, boolean idempotent) {
        try {
            return parse(idempotent ? withTransientRetry(call) : callWithRetry(call));
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.warn("Erreur Google {} : {}", status, Logs.body(e.getResponseBodyAsString()));
            throw new GoogleApiException(switch (status) {
                case 403 -> "Accès refusé par Google (droits insuffisants ou quota atteint)";
                case 404 -> "Élément introuvable chez Google";
                case 429 -> "Google limite les requêtes, réessaie dans un instant";
                default -> status >= 500 ? "Google ne répond pas correctement pour le moment" : "Requête refusée par Google";
            }, status);
        } catch (ResourceAccessException e) {
            throw new GoogleApiException("Google est injoignable (réseau ou délai dépassé)", 0);
        }
    }

    /** Attentes avant chaque nouvel essai d'une lecture après une erreur passagère. */
    static final List<Duration> TRANSIENT_BACKOFF = List.of(Duration.ofMillis(300), Duration.ofMillis(900));

    private String withTransientRetry(Function<String, String> call) {
        for (int attempt = 0; ; attempt++) {
            try {
                return callWithRetry(call);
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                boolean transientError = status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
                if (!transientError || attempt >= TRANSIENT_BACKOFF.size()) {
                    throw e;
                }
                try {
                    Thread.sleep(TRANSIENT_BACKOFF.get(attempt));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private String callWithRetry(Function<String, String> call) {
        try {
            return call.apply(auth.accessToken());
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != 401) {
                throw e;
            }
            auth.invalidateAccessToken();
            return call.apply(auth.accessToken());
        }
    }

    private JsonNode parse(String body) {
        return body == null || body.isBlank() ? json.createObjectNode() : json.readTree(body);
    }
}
