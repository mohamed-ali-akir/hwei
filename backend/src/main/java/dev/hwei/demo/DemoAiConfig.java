package dev.hwei.demo;

import dev.hwei.ai.AgentRunner;
import dev.hwei.ai.OllamaAgentRunner;
import dev.hwei.config.HweiProperties;
import dev.hwei.task.TaskService;
import dev.hwei.usage.UsageService;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import tools.jackson.databind.json.JsonMapper;

/**
 * Moteur d'IA du mode démo : Ollama (local, gratuit) s'il répond avec le modèle installé, sinon des réponses
 * simulées. Aucun client Claude n'est jamais construit ici, même si une clé traîne dans l'environnement
 * ({@link DemoGuard} refuse d'ailleurs de démarrer dans ce cas).
 */
@Configuration
@Profile("demo")
class DemoAiConfig {

    @Bean
    OllamaProbe ollamaProbe(HweiProperties properties, JsonMapper json, Clock clock) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(OllamaProbe.TIMEOUT).build();
        return new OllamaProbe(http, json, clock, properties.ai().ollama());
    }

    /** Seul AgentRunner du contexte : les deux moteurs ne sont pas des beans, pour ne pas créer d'ambiguïté. */
    @Bean
    AgentRunner agentRunner(HweiProperties properties, UsageService usage, JsonMapper json, OllamaProbe probe,
                            DemoCalendar calendar, DemoMailbox mailbox, TaskService tasks, Clock clock) {
        AgentRunner simulated = new SimulatedAgentRunner(calendar, mailbox, tasks, clock);
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        AgentRunner ollama = new OllamaAgentRunner(http, json, usage, properties.ai());
        return (agent, history, input, context) -> probe.ready()
                ? ollama.run(agent, history, input, context)
                : simulated.run(agent, history, input, context);
    }
}
