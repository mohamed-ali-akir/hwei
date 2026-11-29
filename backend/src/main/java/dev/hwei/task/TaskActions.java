package dev.hwei.task;

import dev.hwei.action.ActionExecutor;
import dev.hwei.action.ActionHandler;
import dev.hwei.task.TaskService.TaskDraft;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Changements de tâches proposés par l'agent après la lecture d'un contenu externe (voir
 * {@link TaskSpecialist}) : ils ne s'appliquent qu'une fois confirmés par l'utilisateur.
 */
@Configuration
class TaskActions {

    static final String CREATE = "task.create";
    static final String UPDATE = "task.update";
    static final String COMPLETE = "task.complete";

    @Bean
    ActionHandler taskCreateHandler(TaskService tasks) {
        return handler(CREATE, payload -> "Tâche créée : " + tasks.create(draft(payload)).title());
    }

    @Bean
    ActionHandler taskUpdateHandler(TaskService tasks) {
        return handler(UPDATE, payload -> "Tâche modifiée : "
                + tasks.update(UUID.fromString((String) payload.get("taskId")), draft(payload)).title());
    }

    @Bean
    ActionHandler taskCompleteHandler(TaskService tasks) {
        return handler(COMPLETE, payload -> "Tâche terminée : "
                + tasks.complete(UUID.fromString((String) payload.get("taskId"))).title());
    }

    private static TaskDraft draft(Map<String, Object> payload) {
        return new TaskDraft((String) payload.get("title"), (String) payload.get("notes"),
                instant(payload.get("dueAt")), instant(payload.get("remindAt")));
    }

    private static Instant instant(Object value) {
        return value == null ? null : Instant.parse((String) value);
    }

    private static ActionHandler handler(String kind, java.util.function.Function<Map<String, Object>, String> run) {
        return new ActionHandler() {
            @Override
            public String kind() {
                return kind;
            }

            @Override
            public ActionExecutor executor() {
                return ActionExecutor.SERVER;
            }

            @Override
            public String execute(Map<String, Object> payload) {
                return run.apply(payload);
            }
        };
    }
}
