package dev.hwei.usage;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class UsageMetricsIntegrationTest {

    @Autowired
    UsageService usage;

    @Autowired
    MeterRegistry metrics;

    @Test
    void lesTokensEcritsEnCacheSontComptesCommeLesAutres() {
        usage.recordFree(null, "metriques-test", "modele-test", new TokenCounts(1, 2, 3, 4));

        // Facturés et stockés en base, ils manquaient aux métriques (ré-audit, 04/12/2026).
        assertThat(metrics.counter("hwei.ai.tokens", "agent", "metriques-test", "type", "cache_write").count())
                .isEqualTo(4.0);
        assertThat(metrics.counter("hwei.ai.tokens", "agent", "metriques-test", "type", "cache_read").count())
                .isEqualTo(3.0);
    }
}
