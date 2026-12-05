package dev.hwei.google;

import dev.hwei.common.Logs;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appels authentifiés aux API Google. Si le jeton d'accès est refusé (401), il est rafraîchi
 * puis la requête est rejouée une seule fois.
 */
@Component
@Profile("!demo")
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

    /** Réponse brute d'un lot : son type de contenu (qui porte la limite entre les parties) et son corps. */
    public record Raw(MediaType contentType, String body) {
    }

    /**
     * Lot de requêtes (API batch de Google, corps multipart/mixed). Réservé aux lots de lectures : il est donc
     * retenté comme une lecture après une erreur passagère.
     */
    public Raw postBatch(URI uri, String boundary, String body) {
        return run(token -> {
            var entity = http.post().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.parseMediaType("multipart/mixed; boundary=" + boundary))
                    .body(body.getBytes(StandardCharsets.UTF_8))
                    .retrieve().toEntity(byte[].class);
            // Lu en octets puis décodé en UTF-8 : sans charset dans l'en-tête, une chaîne serait lue en ISO-8859-1.
            byte[] bytes = entity.getBody();
            return new Raw(entity.getHeaders().getContentType(),
                    bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8));
        }, true);
    }

    private JsonNode execute(Function<String, String> call) {
        return execute(call, false);
    }

    private JsonNode execute(Function<String, String> call, boolean idempotent) {
        return parse(run(call, idempotent), idempotent);
    }

    /**
     * @param idempotent la requête peut être rejouée sans effet de bord (lecture) : elle est retentée après une
     *                   erreur passagère de Google (429, 5xx). Un envoi de mail ne l'est jamais, pour ne pas partir deux fois.
     */
    private <T> T run(Function<String, T> call, boolean idempotent) {
        try {
            return idempotent ? withTransientRetry(call) : callWithRetry(call);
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

    private <T> T withTransientRetry(Function<String, T> call) {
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

    private <T> T callWithRetry(Function<String, T> call) {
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

    /**
     * Un corps qui n'est pas du JSON (page HTML d'un proxy, réponse tronquée) devient une erreur Google lisible.
     * Pour une écriture (envoi de mail, création), Google a pu l'exécuter avant que la réponse ne soit abîmée :
     * le message invite à vérifier, pas à recommencer, pour ne pas envoyer ou créer deux fois.
     */
    private JsonNode parse(String body, boolean idempotent) {
        if (body == null || body.isBlank()) {
            return json.createObjectNode();
        }
        try {
            return json.readTree(body);
        } catch (JacksonException e) {
            log.warn("Réponse Google illisible : {}", Logs.body(body));
            throw new GoogleApiException(idempotent
                    ? "Google a renvoyé une réponse illisible, réessaie dans un instant"
                    : "Google a renvoyé une réponse illisible : l'envoi a peut-être eu lieu, vérifie avant de recommencer", 0);
        }
    }
}
