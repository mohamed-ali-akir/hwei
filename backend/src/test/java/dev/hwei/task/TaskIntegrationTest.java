package dev.hwei.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.ai.ToolContext;
import dev.hwei.ai.ToolException;
import dev.hwei.ai.ToolInput;
import dev.hwei.events.EventHub;
import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import dev.hwei.task.TaskService.TaskDraft;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@IntegrationTest
class TaskIntegrationTest {

    @Autowired
    TaskService tasks;

    @Autowired
    TaskSpecialist specialist;

    @Autowired
    ReminderScheduler reminders;

    @Autowired
    EventHub hub;

    @Autowired
    Clock clock;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Environment environment;

    @BeforeEach
    void clean() {
        jdbc.update("delete from task");
    }

    @Test
    void cycleDeVieCompletParLApi() {
        var api = new TestApi(environment);

        var created = api.post("/api/v1/tasks", Map.of("title", "Rendre le TP", "dueAt", "2026-10-21T16:00:00Z"));
        assertThat(created.status()).isEqualTo(201);
        String id = api.json(created).get("id").asString();

        assertThat(api.json(api.get("/api/v1/tasks")).findValuesAsString("title")).containsExactly("Rendre le TP");

        assertThat(api.post("/api/v1/tasks/" + id + "/complete", Map.of()).status()).isEqualTo(200);
        assertThat(api.json(api.get("/api/v1/tasks"))).isEmpty();
        assertThat(api.json(api.get("/api/v1/tasks?filter=DONE"))).hasSize(1);

        assertThat(api.delete("/api/v1/tasks/" + id).status()).isEqualTo(204);
        assertThat(api.post("/api/v1/tasks/" + id + "/complete", Map.of()).status()).isEqualTo(404);
    }

    @Test
    void unTitreVideEstRefuse() {
        var api = new TestApi(environment);

        assertThat(api.post("/api/v1/tasks", Map.of("title", " ")).status()).isEqualTo(400);
    }

    @Test
    void lesTachesAvecEcheanceSontListeesEnPremier() {
        Instant now = clock.instant();
        tasks.create(new TaskDraft("Sans échéance", null, null, null));
        tasks.create(new TaskDraft("Dans deux jours", null, now.plus(2, ChronoUnit.DAYS), null));
        tasks.create(new TaskDraft("Demain", null, now.plus(1, ChronoUnit.DAYS), null));

        assertThat(tasks.list(TaskService.Filter.OPEN, 10))
                .extracting(TaskService.TaskView::title)
                .containsExactly("Demain", "Dans deux jours", "Sans échéance");
    }

    @Test
    void lAgentCreeUneTacheAvecRappelEnRecopiantLHeureEtLeJour() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();
        var tomorrow = java.time.LocalDate.now(clock).plusDays(1);

        String result = tool.call(new ToolInput(Map.of("title", "Appeler le tuteur",
                "when", "demain à 18h30")), ToolContext.background());

        assertThat(result).contains("Tâche créée").contains("Appeler le tuteur").contains("rappel");
        assertThat(tasks.list(TaskService.Filter.OPEN, 10).getFirst().remindAt())
                .isEqualTo(tomorrow.atTime(18, 30).atZone(clock.getZone()).toInstant());
    }

    @Test
    void uneHeureSansJourEstLaProchaineOccurrence() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();
        var now = java.time.ZonedDateTime.now(clock);
        String inOneHour = now.plusHours(1).toLocalTime().withSecond(0).withNano(0).toString();
        String oneHourAgo = now.minusHours(1).toLocalTime().withSecond(0).withNano(0).toString();

        tool.call(new ToolInput(Map.of("title", "Plus tard", "when", "à " + inOneHour.replace(':', 'h'))), ToolContext.background());
        tool.call(new ToolInput(Map.of("title", "Demain", "when", "à " + oneHourAgo.replace(':', 'h'))), ToolContext.background());

        var byTitle = tasks.list(TaskService.Filter.OPEN, 10).stream()
                .collect(java.util.stream.Collectors.toMap(TaskService.TaskView::title, TaskService.TaskView::remindAt));
        assertThat(Duration.between(now.toInstant(), byTitle.get("Plus tard")).toMinutes()).isBetween(58L, 60L);
        assertThat(Duration.between(now.toInstant(), byTitle.get("Demain")).toHours()).isBetween(22L, 23L);
    }

    @Test
    void uneHeureIllisibleEstExpliqueeAuModele() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();

        assertThatThrownBy(() -> tool.call(new ToolInput(Map.of("title", "x", "when", "un de ces jours")),
                ToolContext.background())).isInstanceOf(ToolException.class).hasMessageContaining("Recopie les mots");
    }

    @Test
    void unDelaiRelatifEstCalculeParLeServeurEtNonParLeModele() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();
        Instant before = clock.instant();

        tool.call(new ToolInput(Map.of("title", "Boire de l'eau", "when", "dans 10 minutes")), ToolContext.background());

        Instant remindAt = tasks.list(TaskService.Filter.OPEN, 10).getFirst().remindAt();
        assertThat(remindAt).isBetween(before.plusSeconds(599), clock.instant().plusSeconds(601));
    }

    @Test
    void lAgentRefuseUnRappelDansLePasse() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();

        // Une date passée n'est pas comprise comme un moment à venir : l'erreur l'explique au modèle.
        assertThatThrownBy(() -> tool.call(new ToolInput(Map.of("title", "Trop tard", "when", "2020-01-01")),
                ToolContext.background())).isInstanceOf(ToolException.class);
    }

    @Test
    void lAgentModifieSeulementLesChampsFournis() {
        var task = tasks.create(new TaskDraft("Réviser", "chapitre 3", clock.instant().plus(1, ChronoUnit.DAYS), null));
        var tool = specialist.tools().stream().filter(t -> t.name().equals("update_task")).findFirst().orElseThrow();

        tool.call(new ToolInput(Map.of("task_id", task.id().toString(), "title", "Réviser SQL")), ToolContext.background());

        var updated = tasks.get(task.id());
        assertThat(updated.title()).isEqualTo("Réviser SQL");
        assertThat(updated.notes()).isEqualTo("chapitre 3");
        assertThat(updated.dueAt()).isEqualTo(task.dueAt());
    }

    @Test
    void unIdentifiantInvalideDonneUneErreurExploitableParLeModele() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("complete_task")).findFirst().orElseThrow();

        assertThatThrownBy(() -> tool.call(new ToolInput(Map.of("task_id", "pas-un-uuid")), ToolContext.background()))
                .isInstanceOf(ToolException.class).hasMessageContaining("list_tasks");
    }

    @Test
    void unRappelEchuNestMarqueEnvoyeQueSIlAEteRemis() {
        var task = tasks.create(new TaskDraft("Rappel", null, null, clock.instant().minusSeconds(5)));

        reminders.sendDueReminders(); // aucune appli connectée
        assertThat(tasks.dueReminders(10)).extracting(TaskService.TaskView::id).contains(task.id());

        var emitter = hub.subscribe();
        try {
            reminders.sendDueReminders();
            assertThat(tasks.dueReminders(10)).extracting(TaskService.TaskView::id).doesNotContain(task.id());
        } finally {
            emitter.complete();
        }
    }

    @Test
    void deplacerUnRappelLeReprogramme() {
        var task = tasks.create(new TaskDraft("Rappel", null, null, clock.instant().minusSeconds(5)));
        tasks.markReminded(task.id());

        tasks.update(task.id(), new TaskDraft("Rappel", null, null, clock.instant().minusSeconds(1)));

        assertThat(tasks.dueReminders(10)).extracting(TaskService.TaskView::id).contains(task.id());
    }
}
