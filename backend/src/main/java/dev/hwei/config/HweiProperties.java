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

        public boolean enabled() {
            return apiKey != null && !apiKey.isBlank();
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

    public record Crypto(String key) {
    }
}
