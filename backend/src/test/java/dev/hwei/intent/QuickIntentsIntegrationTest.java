package dev.hwei.intent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dev.hwei.memory.MemoryService;
import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import dev.hwei.support.TestApi.SseEvent;
import dev.hwei.task.TaskService;
import dev.hwei.task.TaskService.TaskDraft;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** Les intentions rapides passent par le vrai chat, sans IA configurée : la règle doit répondre seule. */
@IntegrationTest
class QuickIntentsIntegrationTest {

    @Autowired
    Environment environment;

    @Autowired
    TaskService tasks;

    @Autowired
    MemoryService memory;

    @Autowired
    Clock clock;

    @Autowired
    JdbcTemplate jdbc;

    TestApi api;

    @BeforeEach
    void setUp() {
        api = new TestApi(environment);
        jdbc.update("delete from task");
        jdbc.update("delete from memory_fact");
        jdbc.update("delete from pending_action");
    }

    private JsonNode reply(String message) {
        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", message));
        return events.stream().filter(e -> e.name().equals("message")).findFirst().orElseThrow().data();
    }

    @Test
    void unRappelRelatifEstCreeSansIA() {
        JsonNode answer = reply("Hey Hwei, rappelle-moi de boire de l'eau dans 10 minutes.");

        assertThat(answer.get("agent").asString()).isEqualTo("rapide");
        assertThat(answer.get("content").asString()).contains("« Boire de l'eau »");
        var task = tasks.list(TaskService.Filter.OPEN, 10).getFirst();
        assertThat(task.title()).isEqualTo("Boire de l'eau");
        assertThat(Duration.between(clock.instant(), task.remindAt()).toSeconds()).isCloseTo(600, within(5L));
    }

    @Test
    void lesAutresTournuresDeRappelSontComprises() {
        reply("Rappelle-moi dans une demi-heure d'appeler Paul");
        reply("Dans 2 heures, rappelle-moi de sortir le linge");
        reply("Rappelle-moi de ranger les clés dans le tiroir dans 5 minutes");

        assertThat(tasks.list(TaskService.Filter.OPEN, 10)).extracting(TaskService.TaskView::title)
                .containsExactlyInAnyOrder("Appeler Paul", "Sortir le linge", "Ranger les clés dans le tiroir");
    }

    @Test
    void laChosePuisLeRappelEstComprisEtLeTitreNettoye() {
        JsonNode first = reply("Je dois appeler ma mère demain, préviens-moi vers 8h");
        reply("La lessive, rappelle-le-moi dans 40 minutes");

        assertThat(first.get("agent").asString()).isEqualTo("rapide");
        assertThat(first.get("content").asString()).contains("« Appeler ma mère »").contains("demain à 8 h");
        var titles = tasks.list(TaskService.Filter.OPEN, 10).stream().map(TaskService.TaskView::title).toList();
        assertThat(titles).containsExactlyInAnyOrder("Appeler ma mère", "La lessive");
        var mother = tasks.list(TaskService.Filter.OPEN, 10).stream().filter(t -> t.title().equals("Appeler ma mère")).findFirst().orElseThrow();
        assertThat(mother.remindAt().atZone(clock.getZone()).toLocalTime()).isEqualTo(java.time.LocalTime.of(8, 0));
    }

    @Test
    void lesTournuresAvecUnJourOuLeMomentEnPremierSontComprises() {
        reply("Rappelle-moi demain matin vers 9h30 de réviser les réseaux");
        reply("Demain à 14h, rappelle-moi d'appeler la banque");
        reply("Rappelle-moi de rendre le dossier vendredi");
        reply("Note qu'il faut que je rachète du café");

        var byTitle = tasks.list(TaskService.Filter.OPEN, 10).stream()
                .collect(java.util.stream.Collectors.toMap(TaskService.TaskView::title, t -> t));
        assertThat(byTitle).containsOnlyKeys("Réviser les réseaux", "Appeler la banque", "Rendre le dossier", "Rachète du café");
        var tomorrow = java.time.LocalDate.now(clock).plusDays(1);
        assertThat(byTitle.get("Réviser les réseaux").remindAt().atZone(clock.getZone()).toLocalDateTime())
                .isEqualTo(tomorrow.atTime(9, 30));
        assertThat(byTitle.get("Appeler la banque").remindAt().atZone(clock.getZone()).toLocalDateTime())
                .isEqualTo(tomorrow.atTime(14, 0));
        assertThat(byTitle.get("Rendre le dossier").remindAt().atZone(clock.getZone()).getDayOfWeek())
                .isEqualTo(java.time.DayOfWeek.FRIDAY);
        assertThat(byTitle.get("Rachète du café").remindAt()).as("noter n'ajoute pas de rappel").isNull();
    }

    @Test
    void lesFormulesDePolitesseEtPenseAMeFaireSontComprises() {
        reply("Tu peux me rappeler de prendre mes médicaments dans un quart d'heure ?");
        reply("Pense à me faire sortir le chien demain en fin d'après-midi, genre vers 17h");

        var byTitle = tasks.list(TaskService.Filter.OPEN, 10).stream()
                .collect(java.util.stream.Collectors.toMap(TaskService.TaskView::title, TaskService.TaskView::remindAt));
        assertThat(byTitle).containsOnlyKeys("Prendre mes médicaments", "Sortir le chien");
        assertThat(Duration.between(clock.instant(), byTitle.get("Prendre mes médicaments")).toMinutes()).isBetween(14L, 15L);
        assertThat(byTitle.get("Sortir le chien").atZone(clock.getZone()).toLocalDateTime())
                .isEqualTo(java.time.LocalDate.now(clock).plusDays(1).atTime(17, 0));
    }

    @Test
    void unRappelAUneHeurePreciseEstCree() {
        JsonNode answer = reply("Rappelle-moi de réviser le SQL demain à 18h30");

        assertThat(answer.get("content").asString()).contains("demain à 18 h 30");
        assertThat(tasks.list(TaskService.Filter.OPEN, 10).getFirst().remindAt()).isNotNull();
    }

    @Test
    void ajouterListerEtTerminerUneTache() {
        assertThat(reply("Ajoute la tâche : rendre le TP de réseau").get("content").asString()).contains("Rendre le TP de réseau");
        tasks.create(new TaskDraft("Acheter du pain", null, clock.instant().plus(1, ChronoUnit.DAYS), null));

        String list = reply("Qu'est-ce que j'ai à faire ?").get("content").asString();
        assertThat(list).contains("2 tâches").contains("Rendre le TP de réseau").contains("Acheter du pain (demain");

        assertThat(reply("J'ai fini le TP de réseau").get("content").asString()).contains("terminée");
        assertThat(tasks.list(TaskService.Filter.OPEN, 10)).extracting(TaskService.TaskView::title).containsExactly("Acheter du pain");
    }

    @Test
    void auDelaDeQuinzeTachesLeNombreAnnonceNEstPasFaux() {
        for (int i = 1; i <= 20; i++) {
            tasks.create(new TaskDraft("Tâche " + i, null, null, null));
        }

        String list = reply("Quelles sont mes tâches ?").get("content").asString();

        assertThat(list).contains("plus de 15 tâches").doesNotContain("Tu as 15 tâches");
        assertThat(list.lines().filter(l -> l.startsWith("• "))).hasSize(15);
    }

    @Test
    void uneTacheAmbigueEstLaisseeALIA() {
        tasks.create(new TaskDraft("Réviser le SQL", null, null, null));
        tasks.create(new TaskDraft("Réviser le réseau", null, null, null));

        JsonNode answer = reply("J'ai fini de réviser");

        assertThat(answer.get("agent").asString()).isNotEqualTo("rapide");
        assertThat(tasks.list(TaskService.Filter.OPEN, 10)).hasSize(2);
    }

    @Test
    void retenirUnFait() {
        reply("Retiens que mon tuteur s'appelle M. Durand");

        assertThat(memory.relevantMemories("tuteur")).contains("Mon tuteur s'appelle M. Durand");
    }

    @Test
    void lHeureEstDonneeSansIA() {
        JsonNode answer = reply("Quelle heure est-il ?");

        assertThat(answer.get("agent").asString()).isEqualTo("rapide");
        assertThat(answer.get("content").asString()).startsWith("Il est ");
    }

    @Test
    void uneDemandeComposeeOuInconnueVaALIA() {
        assertThat(reply("Rappelle-moi de boire de l'eau dans 10 minutes et envoie un mail à Paul").get("agent").asString())
                .isEqualTo("hors-ligne");
        assertThat(reply("Rappelle-moi de boire de l'eau dans un moment").get("agent").asString()).isEqualTo("hors-ligne");
        assertThat(reply("Qu'est-ce que j'ai à faire demain matin avant mon rendez-vous ?").get("agent").asString())
                .isEqualTo("hors-ligne");
        assertThat(tasks.list(TaskService.Filter.OPEN, 10)).isEmpty();
    }

    @Test
    void ouvrirUnProjetDuCataloguePasseParUneConfirmation() {
        api.put("/api/v1/pc/catalog", Map.of("projects", List.of(Map.of("name", "StagePilot")),
                "profiles", List.of(Map.of("name", "mode dev"))));

        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Ouvre mon projet stagepilot"));

        assertThat(events).extracting(SseEvent::name).contains("action");
        JsonNode action = events.stream().filter(e -> e.name().equals("action")).findFirst().orElseThrow().data();
        assertThat(action.get("kind").asString()).isEqualTo("pc.open_project");
        assertThat(action.get("status").asString()).isEqualTo("PENDING");

        List<SseEvent> profile = api.postSse("/api/v1/chat", Map.of("message", "Lance le mode dev"));
        assertThat(profile.stream().filter(e -> e.name().equals("action")).findFirst().orElseThrow()
                .data().get("payload").get("profile").asString()).isEqualTo("mode dev");
    }
}
