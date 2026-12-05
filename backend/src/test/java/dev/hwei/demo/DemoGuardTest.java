package dev.hwei.demo;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.config.HweiProperties;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DemoGuardTest {

    private static HweiProperties.Ai ai(String provider, String apiKey) {
        var model = new HweiProperties.Ai.Model("claude-opus-5-5", "low", 1024);
        return new HweiProperties.Ai(provider, "auto",
                new HweiProperties.Ai.Ollama("http://127.0.0.1:11434", "qwen3.5:4b", 8192, false, "2m"),
                apiKey, "", BigDecimal.TEN, Duration.ofSeconds(30), 8, true, model, model,
                Map.of("claude-opus-5-5", new HweiProperties.Ai.Price(BigDecimal.ONE, BigDecimal.ONE,
                        BigDecimal.ONE, BigDecimal.ONE)));
    }

    @Test
    void laDemoDemarreAvecOllamaSurSaBase() {
        assertThatCode(() -> DemoGuard.verify(ai("ollama", ""), "hwei_demo")).doesNotThrowAnyException();
    }

    @Test
    void laDemoRefuseClaudeEtToutAppelPayant() {
        assertThatThrownBy(() -> DemoGuard.verify(ai("anthropic", ""), "hwei_demo"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ollama");
        assertThatThrownBy(() -> DemoGuard.verify(ai("ollama", "cle-factice"), "hwei_demo"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ANTHROPIC_API_KEY");
    }

    @Test
    void laDemoRefuseDeVoirLaVraieBaseQuElleRemettraitAZero() {
        assertThatThrownBy(() -> DemoGuard.verify(ai("ollama", ""), "hwei"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("hwei_demo");
    }
}
