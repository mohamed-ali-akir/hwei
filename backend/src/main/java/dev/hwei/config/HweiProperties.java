package dev.hwei.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Toute la configuration propre à Hwei, validée au démarrage :
 * une valeur manquante ou invalide empêche l'application de démarrer avec un message clair.
 */
@Validated
@ConfigurationProperties("hwei")
public record HweiProperties(
        @Valid @NotNull Security security,
        @Valid @NotNull Cors cors,
        @Valid @NotNull Conversation conversation,
        @Valid @NotNull Ai ai,
        @Valid @NotNull Google google,
        @Valid @NotNull Crypto crypto
) {

    public record Security(
            @NotBlank(message = "définissez HWEI_API_TOKEN (au moins 32 caractères, ex. : openssl rand -hex 32)")
            @Pattern(regexp = ".{32,}", message = "HWEI_API_TOKEN doit faire au moins 32 caractères")
            String apiToken
    ) {
    }

    public record Cors(@NotEmpty List<String> allowedOrigins) {
    }

    public record Conversation(@Min(2) @Max(200) int historySize) {
    }

    public record Ai(
            /* « ollama » (gratuit, local) ou « anthropic » (Claude, payant). */
            @NotBlank @Pattern(regexp = "ollama|anthropic") String provider,
            /* Le chef délègue-t-il à des spécialistes ? auto : oui avec Claude, non (mode direct) avec Ollama. */
            @NotBlank @Pattern(regexp = "auto|on|off") String delegation,
            @Valid @NotNull Ollama ollama,
            String apiKey,
            /* Vide en production ; sert aux tests pour viser un faux serveur. */
            String baseUrl,
            @NotNull @DecimalMin("0") BigDecimal monthlyBudgetUsd,
            @NotNull Duration requestTimeout,
            @Min(1) @Max(32) int maxToolIterations,
            boolean refusalFallback,
            @Valid @NotNull Model chef,
            @Valid @NotNull Model specialist,
            @NotEmpty Map<String, @Valid Price> pricing
    ) {

        /** L'IA est utilisable : Ollama est toujours tenté, Claude exige une clé. */
        public boolean enabled() {
            return usesOllama() || (apiKey != null && !apiKey.isBlank());
        }

        public boolean delegates() {
            return switch (delegation) {
                case "on" -> true;
                case "off" -> false;
                default -> !usesOllama();
            };
        }

        public boolean usesOllama() {
            return "ollama".equals(provider);
        }

        /**
         * @param contextSize taille du contexte en tokens (8 192 : un modèle 8B et son cache tiennent dans 8 Go de mémoire graphique)
         * @param think       laisser le modèle « réfléchir » avant de répondre (plus juste, mais plus lent)
         */
        public record Ollama(
                @NotBlank String baseUrl,
                @NotBlank String model,
                @Min(2048) @Max(131072) int contextSize,
                boolean think,
                @NotBlank String keepAlive
        ) {
        }

        public record Model(
                @NotBlank String model,
                @NotBlank @Pattern(regexp = "low|medium|high|xhigh|max") String effort,
                @Min(1024) long maxTokens
        ) {
        }

        /** Prix en dollars par million de tokens. */
        public record Price(
                @NotNull BigDecimal input,
                @NotNull BigDecimal output,
                @NotNull BigDecimal cacheRead,
                @NotNull BigDecimal cacheWrite
        ) {
        }
    }

    public record Google(
            String clientId,
            String clientSecret,
            @NotBlank String redirectUri,
            @NotBlank String authorizationUrl,
            @NotBlank String tokenUrl,
            @NotBlank String revokeUrl,
            @NotBlank String calendarApiUrl,
            @NotBlank String gmailApiUrl
    ) {

        public boolean enabled() {
            return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
        }
    }

    /** @param previousKey ancienne clé, gardée le temps d'une rotation (voir SecretCipher) */
    public record Crypto(String key, String previousKey) {
    }
}
