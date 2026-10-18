package dev.hwei.ai;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import dev.hwei.assistant.Assistant;
import dev.hwei.assistant.OfflineAssistant;
import dev.hwei.common.UserFacingException;
import dev.hwei.config.HweiProperties;
import dev.hwei.usage.UsageService;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Branche l'IA si une clé d'API est configurée. Sans clé, Hwei démarre quand même en mode dégradé :
 * les tâches, l'historique et l'appli PC fonctionnent, et l'assistant explique comment activer l'IA.
 */
@Configuration
class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    @Bean
    AgentRunner agentRunner(HweiProperties properties, UsageService usage) {
        HweiProperties.Ai ai = properties.ai();
        if (!ai.enabled()) {
            log.warn("ANTHROPIC_API_KEY n'est pas définie : l'IA est désactivée");
            return (agent, history, input, context) -> {
                throw new UserFacingException("L'IA n'est pas configurée (ANTHROPIC_API_KEY manquante).");
            };
        }
        var builder = AnthropicOkHttpClient.builder()
                .apiKey(ai.apiKey())
                .timeout(ai.requestTimeout())
                .maxRetries(2);
        if (ai.baseUrl() != null && !ai.baseUrl().isBlank()) {
            builder.baseUrl(ai.baseUrl());
        }
        return new AnthropicAgentRunner(builder.build(), usage, ai);
    }

    @Bean
    Assistant assistant(HweiProperties properties, AgentRunner runner, ObjectProvider<Specialist> specialists,
                        ObjectProvider<ChefToolProvider> chefTools, ObjectProvider<MemoryContext> memory, Clock clock) {
        if (!properties.ai().enabled()) {
            return new OfflineAssistant();
        }
        return new ChefAssistant(runner,
                specialists.orderedStream().toList(),
                chefTools.orderedStream().flatMap(provider -> provider.chefTools().stream()).toList(),
                memory.getIfAvailable(() -> MemoryContext.NONE),
                properties.ai(), clock);
    }
}
