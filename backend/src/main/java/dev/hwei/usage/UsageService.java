package dev.hwei.usage;

import dev.hwei.common.UserFacingException;
import dev.hwei.config.HweiProperties;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Enregistre le coût de chaque appel au modèle et fait respecter le budget mensuel. */
@Service
public class UsageService {

    private static final Logger log = LoggerFactory.getLogger(UsageService.class);
    private static final BigDecimal ONE_MILLION = BigDecimal.valueOf(1_000_000);
    /** Taille des colonnes {@code agent} et {@code model} de la table {@code llm_usage}. */
    static final int COLUMN_MAX = 64;

    private final LlmUsageRepository repository;
    private final Clock clock;
    private final BigDecimal monthlyBudget;
    private final Map<String, HweiProperties.Ai.Price> pricing;

    private final MeterRegistry metrics;

    UsageService(LlmUsageRepository repository, Clock clock, HweiProperties properties, MeterRegistry metrics) {
        this.repository = repository;
        this.clock = clock;
        this.monthlyBudget = properties.ai().monthlyBudgetUsd();
        this.pricing = properties.ai().pricing();
        this.metrics = metrics;
    }

    public record MonthlyUsage(BigDecimal costUsd, BigDecimal budgetUsd, long requests) {
    }

    @Transactional
    public BigDecimal record(UUID conversationId, String agent, String model, TokenCounts tokens) {
        return record(conversationId, agent, model, tokens, cost(model, tokens));
    }

    /** Pour un modèle local (Ollama) : les tokens sont suivis, le coût est nul. */
    @Transactional
    public BigDecimal recordFree(UUID conversationId, String agent, String model, TokenCounts tokens) {
        return record(conversationId, agent, model, tokens, BigDecimal.ZERO);
    }

    private BigDecimal record(UUID conversationId, String agent, String model, TokenCounts tokens, BigDecimal cost) {
        // Colonnes en VARCHAR(64) : un long nom de modèle Ollama (« hf.co/… ») ferait échouer chaque réponse.
        repository.save(new LlmUsage(conversationId, fit(agent), fit(model), tokens, cost, clock.instant()));
        // Métriques exposées sur /actuator/metrics (authentifié) : appels, tokens et coût par agent.
        metrics.counter("hwei.ai.calls", "agent", agent, "model", model).increment();
        metrics.counter("hwei.ai.tokens", "agent", agent, "type", "input").increment(tokens.input());
        metrics.counter("hwei.ai.tokens", "agent", agent, "type", "output").increment(tokens.output());
        metrics.counter("hwei.ai.tokens", "agent", agent, "type", "cache_read").increment(tokens.cacheRead());
        metrics.counter("hwei.ai.tokens", "agent", agent, "type", "cache_write").increment(tokens.cacheWrite());
        metrics.counter("hwei.ai.cost.usd", "agent", agent).increment(cost.doubleValue());
        return cost;
    }

    private static String fit(String value) {
        return value.length() <= COLUMN_MAX ? value : value.substring(0, COLUMN_MAX);
    }

    /** @throws UserFacingException si le budget du mois est atteint (un budget de 0 signifie « illimité ») */
    @Transactional(readOnly = true)
    public void ensureBudgetAvailable() {
        if (monthlyBudget.signum() == 0) {
            return;
        }
        BigDecimal spent = repository.totalCostSince(startOfMonth());
        if (spent.compareTo(monthlyBudget) >= 0) {
            throw new UserFacingException("Le budget IA du mois (" + monthlyBudget.setScale(2, RoundingMode.HALF_UP)
                    + " $) est atteint. Augmente HWEI_AI_MONTHLY_BUDGET_USD ou attends le mois prochain.");
        }
    }

    @Transactional(readOnly = true)
    public MonthlyUsage currentMonth() {
        Instant since = startOfMonth();
        return new MonthlyUsage(repository.totalCostSince(since).setScale(4, RoundingMode.HALF_UP),
                monthlyBudget, repository.countSince(since));
    }

    BigDecimal cost(String model, TokenCounts tokens) {
        HweiProperties.Ai.Price price = pricing.get(model);
        if (price == null) {
            // Mieux vaut surestimer que laisser filer le budget : on applique le tarif connu le plus cher.
            log.warn("Pas de tarif configuré pour le modèle {}, application du tarif le plus élevé", model);
            price = pricing.values().stream()
                    .max((a, b) -> a.output().compareTo(b.output()))
                    .orElseThrow();
        }
        BigDecimal total = price.input().multiply(BigDecimal.valueOf(tokens.input()))
                .add(price.output().multiply(BigDecimal.valueOf(tokens.output())))
                .add(price.cacheRead().multiply(BigDecimal.valueOf(tokens.cacheRead())))
                .add(price.cacheWrite().multiply(BigDecimal.valueOf(tokens.cacheWrite())));
        return total.divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
    }

    private Instant startOfMonth() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        return now.withDayOfMonth(1).toLocalDate().atStartOfDay(now.getZone()).toInstant();
    }
}
