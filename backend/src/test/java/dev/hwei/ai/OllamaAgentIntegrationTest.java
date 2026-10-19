package dev.hwei.ai;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.support.FakeOllamaServer;
import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import dev.hwei.support.TestApi.SseEvent;
import dev.hwei.task.TaskService;
import dev.hwei.usage.UsageService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** Le moteur Ollama avec délégation (chef + spécialistes), les vrais agents de Hwei et un faux serveur Ollama. */
@IntegrationTest
class OllamaAgentIntegrationTest {

    static final FakeOllamaServer ollama = new FakeOllamaServer();

    @DynamicPropertySource
    static void ai(DynamicPropertyRegistry registry) {
        registry.add("hwei.ai.provider", () -> "ollama");
        registry.add("hwei.ai.ollama.base-url", ollama::baseUrl);
        registry.add("hwei.ai.ollama.model", () -> "qwen3:8b");
        registry.add("hwei.ai.delegation", () -> "on");
    }

    @Autowired
    Environment environment;

    @Autowired
    UsageService usage;

    @Autowired
    TaskService tasks;

    @Autowired
    JdbcTemplate jdbc;

    TestApi api;

    @BeforeEach
    void setUp() {
        api = new TestApi(environment);
        ollama.reset();
        jdbc.update("delete from llm_usage");
        jdbc.update("delete from task");
    }

    @AfterAll
    static void stop() {
        ollama.close();
    }

    @Test
    void leChefLocalRepondEtNeCouteRien() {
        ollama.replyText("<think>réflexion interne</think>Bonjour !");

        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Salut"));

        assertThat(events.get(1).data().get("content").asString()).isEqualTo("Bonjour !");
        JsonNode request = ollama.requests().getFirst();
        assertThat(request.get("model").asString()).isEqualTo("qwen3:8b");
        assertThat(request.get("stream").asBoolean()).isFalse();
        assertThat(request.get("think").asBoolean()).isFalse();
        assertThat(request.get("options").get("num_ctx").asInt()).isEqualTo(8192);
        assertThat(request.get("messages").get(0).get("role").asString()).isEqualTo("system");
        assertThat(request.get("tools").findValuesAsString("name")).contains("ask_taches", "remember");

        var month = usage.currentMonth();
        assertThat(month.requests()).isEqualTo(1);
        assertThat(month.costUsd()).isEqualByComparingTo("0");
    }

    @Test
    void leChefDelegueAuxVraisSpecialistesQuiCreentLaTache() {
        ollama
                .replyToolCall("ask_taches", Map.of("instruction", "Crée la tâche « Boire de l'eau »"))
                .replyToolCall("create_task", Map.of("title", "Boire de l'eau"))
                .replyText("Tâche créée.")
                .replyText("C'est noté, je t'ai ajouté la tâche.");

        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Ajoute « boire de l'eau »"));

        assertThat(events).extracting(SseEvent::name).containsExactly("conversation", "progress", "message", "done");
        assertThat(tasks.list(TaskService.Filter.OPEN, 10)).extracting(TaskService.TaskView::title)
                .containsExactly("Boire de l'eau");

        List<JsonNode> requests = ollama.requests();
        assertThat(requests).hasSize(4);
        // Le spécialiste ne voit que ses propres outils.
        assertThat(requests.get(1).get("tools").findValuesAsString("name"))
                .containsExactlyInAnyOrder("list_tasks", "create_task", "update_task", "complete_task");
        // Le résultat de l'outil revient au modèle sous forme de message « tool ».
        JsonNode toolMessage = requests.get(2).get("messages").get(3);
        assertThat(toolMessage.get("role").asString()).isEqualTo("tool");
        assertThat(toolMessage.get("tool_name").asString()).isEqualTo("create_task");
        assertThat(toolMessage.get("content").asString()).contains("Tâche créée").contains("Boire de l'eau");
    }

    @Test
    void desArgumentsEnChaineJsonSontAcceptes() {
        ollama
                .replyToolCallWithStringArguments("remember", "{\"fact\": \"Il aime le thé\"}")
                .replyText("Retenu.");

        api.postSse("/api/v1/chat", Map.of("message", "J'aime le thé, garde-le en tête"));

        JsonNode toolMessage = ollama.requests().get(1).get("messages").get(3);
        assertThat(toolMessage.get("content").asString()).startsWith("Retenu : Il aime le thé");
        jdbc.update("delete from memory_fact");
    }

    @Test
    void uneErreurDOutilEstSignaleeAuModele() {
        ollama.replyToolCall("ask_taches", Map.of()).replyText("Je reformule.");

        api.postSse("/api/v1/chat", Map.of("message", "Teste"));

        JsonNode toolMessage = ollama.requests().get(1).get("messages").get(3);
        assertThat(toolMessage.get("content").asString()).startsWith("ERREUR :").contains("instruction");
    }

    @Test
    void unModeleNonInstalleEstExpliqueAvecLaCommandeAFaire() {
        ollama.replyError(404, "{\"error\":\"model \\\"qwen3:8b\\\" not found, try pulling it first\"}");

        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Salut"));

        assertThat(events.get(1).name()).isEqualTo("error");
        assertThat(events.get(1).data().get("message").asString()).contains("ollama pull qwen3:8b");
    }

    @Test
    void unModeleQuiBoucleEstArreteParLePlafondDAppels() {
        for (int i = 0; i < ToolContext.MAX_CALLS_PER_MESSAGE + 5; i++) {
            ollama.replyToolCall("recall", Map.of("query", "encore"));
        }

        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Boucle"));

        assertThat(events).extracting(SseEvent::name).contains("error");
        assertThat(ollama.requests()).hasSizeLessThanOrEqualTo(ToolContext.MAX_CALLS_PER_MESSAGE);
    }
}
