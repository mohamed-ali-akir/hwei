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
    void lAgentCreeUneTacheAvecRappel() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();
        String in2h = clock.instant().plus(2, ChronoUnit.HOURS).atZone(clock.getZone()).toLocalDateTime()
                .truncatedTo(ChronoUnit.MINUTES).toString();

        String result = tool.call(new ToolInput(Map.of("title", "Appeler le tuteur", "remind_at", in2h)),
                ToolContext.background());

        assertThat(result).contains("Tâche créée").contains("Appeler le tuteur").contains("rappel");
        assertThat(tasks.list(TaskService.Filter.OPEN, 10).getFirst().remindAt()).isNotNull();
    }

    @Test
    void unDelaiRelatifEstCalculeParLeServeurEtNonParLeModele() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();
        Instant before = clock.instant();

        tool.call(new ToolInput(Map.of("title", "Boire de l'eau", "remind_in_minutes", 10)), ToolContext.background());

        Instant remindAt = tasks.list(TaskService.Filter.OPEN, 10).getFirst().remindAt();
        assertThat(remindAt).isBetween(before.plusSeconds(599), clock.instant().plusSeconds(601));
    }

    @Test
    void lAgentRefuseUnRappelDansLePasse() {
        var tool = specialist.tools().stream().filter(t -> t.name().equals("create_task")).findFirst().orElseThrow();

        assertThatThrownBy(() -> tool.call(new ToolInput(Map.of("title", "Trop tard", "remind_at", "2020-01-01T09:00")),
                ToolContext.background())).isInstanceOf(ToolException.class).hasMessageContaining("passé");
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
