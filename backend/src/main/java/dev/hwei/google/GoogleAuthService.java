package dev.hwei.google;

import dev.hwei.config.HweiProperties;
import dev.hwei.crypto.SecretCipher;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Connexion OAuth 2.0 à Google pour une appli de bureau : redirection vers 127.0.0.1, PKCE (S256)
 * et paramètre {@code state} à usage unique contre les attaques CSRF.
 * Seul le jeton de rafraîchissement est conservé, chiffré ; le jeton d'accès reste en mémoire.
 * Jamais créé en mode démo : aucune connexion à Google n'y est possible.
 */
@Service
@Profile("!demo")
public class GoogleAuthService implements GoogleConnection {

    private static final Logger log = LoggerFactory.getLogger(GoogleAuthService.class);

    static final String SCOPES = String.join(" ",
            "openid", "email",
            "https://www.googleapis.com/auth/calendar.events",
            "https://www.googleapis.com/auth/gmail.readonly",
            "https://www.googleapis.com/auth/gmail.send");
    static final Duration AUTHORIZATION_TTL = Duration.ofMinutes(10);
    static final Duration EXPIRY_MARGIN = Duration.ofSeconds(60);
    /** Contexte lié au chiffré (AAD) : ce secret ne se déchiffre que pour cette colonne. */
    static final String REFRESH_TOKEN_CONTEXT = "google_account.refresh_token";

    private final HweiProperties.Google config;
    private final GoogleAccountRepository accounts;
    private final SecretCipher cipher;
    private final RestClient http;
    private final JsonMapper json;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, PendingAuthorization> pending = new ConcurrentHashMap<>();
    private volatile AccessToken accessToken;

    GoogleAuthService(HweiProperties properties, GoogleAccountRepository accounts, SecretCipher cipher,
                      RestClient googleRestClient, JsonMapper json, Clock clock) {
        this.config = properties.google();
        this.accounts = accounts;
        this.cipher = cipher;
        this.http = googleRestClient;
        this.json = json;
        this.clock = clock;
    }

    private record PendingAuthorization(String codeVerifier, Instant expiresAt) {
    }

    private record AccessToken(String value, Instant expiresAt) {
    }

    @Transactional(readOnly = true)
    @Override
    public Status status() {
        return accounts.findById(GoogleAccount.SINGLETON_ID)
                .map(a -> new Status(config.enabled(), true, a.getEmail(), a.getConnectedAt()))
                .orElse(new Status(config.enabled(), false, null, null));
    }

    /** @return l'URL à ouvrir dans le navigateur pour autoriser Hwei */
    @Override
    public String startAuthorization() {
        requireConfigured();
        if (!cipher.available()) {
            throw new GoogleNotConnectedException(
                    "Définis HWEI_ENCRYPTION_KEY avant de connecter Google : le jeton doit être chiffré.");
        }
        Instant now = clock.instant();
        pending.values().removeIf(p -> p.expiresAt().isBefore(now));
        String state = randomToken(32);
        String verifier = randomToken(64);
        pending.put(state, new PendingAuthorization(verifier, now.plus(AUTHORIZATION_TTL)));
        return UriComponentsBuilder.fromUriString(config.authorizationUrl())
                .queryParam("client_id", config.clientId())
                .queryParam("redirect_uri", config.redirectUri())
                .queryParam("response_type", "code")
                .queryParam("scope", SCOPES)
                .queryParam("state", state)
                .queryParam("code_challenge", challenge(verifier))
                .queryParam("code_challenge_method", "S256")
                .queryParam("access_type", "offline")
                .queryParam("prompt", "consent")
                .encode()
                .build()
                .toUriString();
    }

    /**
     * Échange le code reçu sur la page de retour contre des jetons, puis enregistre le compte. Sans transaction
     * englobante : l'appel à Google ne garde pas une connexion à la base ouverte, l'enregistrement a la sienne.
     */
    @Override
    public Status completeAuthorization(String code, String state) {
        requireConfigured();
        PendingAuthorization authorization = state == null ? null : pending.remove(state);
        if (authorization == null || authorization.expiresAt().isBefore(clock.instant())) {
            throw new IllegalArgumentException("Lien de connexion expiré ou invalide. Recommence depuis Hwei.");
        }
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("client_id", config.clientId());
        form.add("client_secret", config.clientSecret());
        form.add("redirect_uri", config.redirectUri());
        form.add("code_verifier", authorization.codeVerifier());
        JsonNode tokens = postToken(form);

        String refreshToken = tokens.path("refresh_token").asString(null);
        if (refreshToken == null) {
            throw new IllegalStateException("Google n'a pas fourni de jeton de rafraîchissement");
        }
        String email = emailFromIdToken(tokens.path("id_token").asString(null));
        accounts.save(new GoogleAccount(email, cipher.encrypt(refreshToken, REFRESH_TOKEN_CONTEXT),
                tokens.path("scope").asString(SCOPES), clock.instant()));
        cacheAccessToken(tokens);
        log.info("Compte Google connecté : {}", email);
        return status();
    }

    /**
     * Au démarrage, rechiffre le jeton enregistré s'il date de l'ancien format (sans contexte) ou d'une
     * clé précédente : après une rotation, {@code HWEI_ENCRYPTION_KEY_PREVIOUS} peut alors être retirée.
     * Un échec n'empêche pas le démarrage : le jeton reste lisible tant que l'ancienne clé est fournie.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void reencryptStoredToken() {
        if (!cipher.available()) {
            return;
        }
        accounts.findById(GoogleAccount.SINGLETON_ID).ifPresent(account -> {
            if (!cipher.needsReencryption(account.getRefreshToken())) {
                return;
            }
            try {
                String token = cipher.decrypt(account.getRefreshToken(), REFRESH_TOKEN_CONTEXT);
                account.replaceRefreshToken(cipher.encrypt(token, REFRESH_TOKEN_CONTEXT));
                accounts.save(account);
                log.info("Jeton Google rechiffré au format actuel");
            } catch (RuntimeException e) {
                // Le message ne contient jamais le jeton : seulement la cause (clé changée, format inconnu).
                log.warn("Jeton Google non rechiffré : {}", e.getMessage());
            }
        });
    }

    /** Révoque le jeton chez Google puis supprime le compte ; l'appel réseau se fait hors transaction. */
    @Override
    public void disconnect() {
        accounts.findById(GoogleAccount.SINGLETON_ID).ifPresent(account -> {
            try {
                var form = new LinkedMultiValueMap<String, String>();
                form.add("token", cipher.decrypt(account.getRefreshToken(), REFRESH_TOKEN_CONTEXT));
                http.post().uri(config.revokeUrl()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(form).retrieve().toBodilessEntity();
            } catch (RuntimeException e) {
                // On supprime quand même localement : l'utilisateur veut couper l'accès.
                log.warn("Révocation du jeton Google impossible : {}", e.getMessage());
            }
            accounts.delete(account);
        });
        accessToken = null;
    }

    /** Jeton d'accès valide, rafraîchi si nécessaire. */
    public String accessToken() {
        AccessToken current = accessToken;
        if (current != null && current.expiresAt().isAfter(clock.instant().plus(EXPIRY_MARGIN))) {
            return current.value();
        }
        return refresh();
    }

    /** Le jeton a été refusé par une API : on le jette pour forcer un rafraîchissement. */
    void invalidateAccessToken() {
        accessToken = null;
    }

    private synchronized String refresh() {
        AccessToken current = accessToken;
        if (current != null && current.expiresAt().isAfter(clock.instant().plus(EXPIRY_MARGIN))) {
            return current.value(); // rafraîchi entre-temps par un autre thread
        }
        requireConfigured();
        GoogleAccount account = accounts.findById(GoogleAccount.SINGLETON_ID)
                .orElseThrow(() -> new GoogleNotConnectedException(
                        "Google n'est pas connecté. Connecte ton compte dans les réglages de Hwei."));
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", readRefreshToken(account));
        form.add("client_id", config.clientId());
        form.add("client_secret", config.clientSecret());
        try {
            return cacheAccessToken(postToken(form));
        } catch (GoogleRevokedException e) {
            accounts.delete(account);
            throw new GoogleNotConnectedException("L'accès Google a été révoqué. Reconnecte ton compte dans Hwei.");
        }
    }

    /**
     * Jeton de rafraîchissement en clair. Illisible (clé HWEI_ENCRYPTION_KEY changée, valeur abîmée) : seule une
     * reconnexion le remplace (ADR 0009). L'erreur devient alors « Google non connecté », que les spécialistes
     * expliquent au modèle et que l'API rend en 503, au lieu d'une erreur interne sans consigne.
     */
    private String readRefreshToken(GoogleAccount account) {
        try {
            return cipher.decrypt(account.getRefreshToken(), REFRESH_TOKEN_CONTEXT);
        } catch (IllegalStateException | IllegalArgumentException e) {
            // Le message ne contient jamais le jeton : seulement la cause.
            throw new GoogleNotConnectedException("Le jeton Google enregistré est illisible (" + e.getMessage()
                    + "). Reconnecte ton compte Google dans les réglages de Hwei.");
        }
    }

    private String cacheAccessToken(JsonNode tokens) {
        String value = tokens.path("access_token").asString(null);
        if (value == null) {
            throw new IllegalStateException("Réponse de Google sans jeton d'accès");
        }
        long expiresIn = tokens.path("expires_in").asLong(3600);
        accessToken = new AccessToken(value, clock.instant().plusSeconds(expiresIn));
        return value;
    }

    private JsonNode postToken(LinkedMultiValueMap<String, String> form) {
        try {
            String body = http.post().uri(config.tokenUrl())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(String.class);
            return json.readTree(body);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 400 && e.getResponseBodyAsString().contains("invalid_grant")) {
                throw new GoogleRevokedException();
            }
            throw new GoogleNotConnectedException("Google a refusé la connexion (" + e.getStatusCode().value() + ")");
        }
    }

    /**
     * L'id_token vient directement du point de terminaison de jetons de Google, en HTTPS :
     * la spécification OpenID Connect permet alors de lire ses informations sans vérifier la signature.
     */
    private String emailFromIdToken(String idToken) {
        if (idToken == null) {
            return null;
        }
        String[] parts = idToken.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
            return json.readTree(new String(payload, StandardCharsets.UTF_8)).path("email").asString(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void requireConfigured() {
        if (!config.enabled()) {
            throw new GoogleNotConnectedException(
                    "Google n'est pas configuré : ajoute GOOGLE_CLIENT_ID et GOOGLE_CLIENT_SECRET dans .env.");
        }
    }

    private String randomToken(int bytes) {
        byte[] buffer = new byte[bytes];
        random.nextBytes(buffer);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
    }

    static String challenge(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class GoogleRevokedException extends RuntimeException {
        GoogleRevokedException() {
            super(null, null, false, false);
        }
    }
}
