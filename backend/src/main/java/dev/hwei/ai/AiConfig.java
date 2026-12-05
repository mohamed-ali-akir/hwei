package dev.hwei.ai;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import dev.hwei.assistant.Assistant;
import dev.hwei.assistant.OfflineAssistant;
import dev.hwei.common.UserFacingException;
import dev.hwei.config.HweiProperties;
import dev.hwei.intent.QuickIntent;
import dev.hwei.intent.RoutingAssistant;
import dev.hwei.usage.UsageService;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import tools.jackson.databind.json.JsonMapper;

/**
 * Choisit le moteur d'IA : Ollama (gratuit, local, par défaut) ou Claude (payant, si une clé est fournie).
 * Sans moteur utilisable, Hwei démarre quand même en mode dégradé : tâches, historique et appli PC
 * fonctionnent, et l'assistant explique comment activer l'IA.
 */
@Configuration
class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    /** En mode démo, le moteur vient de DemoAiConfig : Ollama s'il répond, sinon des réponses simulées, jamais Claude. */
    @Bean
    @Profile("!demo")
    AgentRunner agentRunner(HweiProperties properties, UsageService usage, JsonMapper json) {
        HweiProperties.Ai ai = properties.ai();
        if (ai.usesOllama()) {
            log.info("IA locale : Ollama, modèle {} sur {}", ai.ollama().model(), ai.ollama().baseUrl());
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            return new OllamaAgentRunner(http, json, usage, ai);
        }
        if (!ai.enabled()) {
            log.warn("ANTHROPIC_API_KEY n'est pas définie : l'IA est désactivée");
            return (agent, history, input, context) -> {
                throw new UserFacingException("L'IA n'est pas configurée (ANTHROPIC_API_KEY manquante).");
            };
        }
        log.info("IA : Claude ({})", ai.chef().model());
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
                        ObjectProvider<ChefToolProvider> chefTools, ObjectProvider<MemoryContext> memory,
                        ObjectProvider<QuickIntent> intents, Clock clock) {
        Assistant ai = properties.ai().enabled()
                ? new ChefAssistant(runner,
                        specialists.orderedStream().toList(),
                        chefTools.orderedStream().flatMap(provider -> provider.chefTools().stream()).toList(),
                        memory.getIfAvailable(() -> MemoryContext.NONE),
                        properties.ai(), clock)
                : new OfflineAssistant();
        // Les demandes simples sont traitées par des règles, sans IA ; le reste va à l'assistant.
        return new RoutingAssistant(intents.orderedStream().toList(), ai);
    }
}
