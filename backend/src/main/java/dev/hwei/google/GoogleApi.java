package dev.hwei.google;

import dev.hwei.common.Logs;
import java.net.URI;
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
                .retrieve().body(String.class));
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
        try {
            return parse(callWithRetry(call));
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
