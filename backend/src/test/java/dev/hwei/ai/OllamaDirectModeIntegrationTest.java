package dev.hwei.ai;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.support.FakeOllamaServer;
import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import dev.hwei.support.TestApi.SseEvent;
import dev.hwei.task.TaskService;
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

/** Réglages par défaut avec Ollama : mode direct (un seul agent), outils réduits, nouvel essai. */
@IntegrationTest
class OllamaDirectModeIntegrationTest {

    static final FakeOllamaServer ollama = new FakeOllamaServer();

    @DynamicPropertySource
    static void ai(DynamicPropertyRegistry registry) {
        registry.add("hwei.ai.provider", () -> "ollama");
        registry.add("hwei.ai.ollama.base-url", ollama::baseUrl);
    }

    @Autowired
    Environment environment;

    @Autowired
    TaskService tasks;

    @Autowired
    JdbcTemplate jdbc;

    TestApi api;

    @BeforeEach
    void setUp() {
        api = new TestApi(environment);
        ollama.reset();
        jdbc.update("delete from task");
        jdbc.update("delete from google_account");
    }

    @AfterAll
    static void stop() {
        ollama.close();
    }

    @Test
    void lAgentUniqueAgitEnDeuxAppelsSeulement() {
        ollama.replyToolCall("create_task", Map.of("title", "Préparer l'oral", "when", "dans une heure"))
                .replyText("C'est noté.");

        // Formulation hors des règles rapides : elle passe bien par le modèle.
        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Il faudrait que je prépare l'oral, préviens-moi tout à l'heure"));

        assertThat(events.stream().filter(e -> e.name().equals("message")).findFirst().orElseThrow()
                .data().get("content").asString()).isEqualTo("C'est noté.");
        assertThat(ollama.requests()).hasSize(2);
        assertThat(tasks.list(TaskService.Filter.OPEN, 10).getFirst().remindAt()).isNotNull();
    }

    @Test
    void uneReponseIlliseDuModeleNeCassePasLeBrief() {
        ollama.replyError(200, "<html>proxy</html>"); // 200 mais pas du JSON

        var response = api.get("/api/v1/briefing?summary=true");

        // Avant : JacksonException non attrapée, erreur 500 et brief perdu en entier (ré-audit, 04/12/2026).
        assertThat(response.status()).isEqualTo(200);
        JsonNode briefing = api.json(response);
        assertThat(ollama.requests()).hasSize(1);
        assertThat(briefing.get("summary").isNull()).isTrue();
        assertThat(briefing.get("events").get("unavailable").asString()).contains("Google n'est pas connecté");
    }

    @Test
    void lesOutilsGoogleNeSontPasProposesSansCompteConnecte() {
        ollama.replyText("Bonjour !");

        api.postSse("/api/v1/chat", Map.of("message", "Salut"));

        JsonNode request = ollama.requests().getFirst();
        assertThat(request.get("model").asString()).isEqualTo("qwen3.5:4b");
        assertThat(request.get("keep_alive").asString()).isEqualTo("2m");
        List<String> tools = request.get("tools").findValuesAsString("name");
        assertThat(tools).contains("create_task", "remember", "list_pc_capabilities")
                .doesNotContain("list_events", "search_mails", "propose_mail")
                .noneMatch(name -> name.startsWith("ask_"));
    }

    @Test
    void unAppelDOutilEcritEnTexteDonneDroitAUnNouvelEssai() {
        ollama.replyText("{\"name\": \"list_tasks\", \"arguments\": {}}")
                .replyToolCall("list_tasks", Map.of())
                .replyText("Tu n'as aucune tâche.");

        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Fais le point sur ce qui m'attend"));

        assertThat(events.stream().filter(e -> e.name().equals("message")).findFirst().orElseThrow()
                .data().get("content").asString()).isEqualTo("Tu n'as aucune tâche.");
        JsonNode retry = ollama.requests().get(1).get("messages");
        assertThat(retry.get(retry.size() - 1).get("content").asString()).isEqualTo(OllamaAgentRunner.RETRY_HINT);
    }

    @Test
    void lesReglesRapidesEvitentToutAppelAuModele() {
        api.postSse("/api/v1/chat", Map.of("message", "Rappelle-moi de m'étirer dans 20 minutes"));

        assertThat(ollama.requests()).isEmpty();
        assertThat(tasks.list(TaskService.Filter.OPEN, 10)).extracting(TaskService.TaskView::title).containsExactly("M'étirer");
    }
}
