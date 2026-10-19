package dev.hwei.task;

import dev.hwei.ai.AgentTool;
import dev.hwei.ai.Schemas;
import dev.hwei.ai.Specialist;
import dev.hwei.ai.ToolContext;
import dev.hwei.ai.ToolException;
import dev.hwei.ai.ToolInput;
import dev.hwei.common.NotFoundException;
import dev.hwei.task.TaskService.TaskDraft;
import dev.hwei.task.TaskService.TaskView;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Agent « Tâches » : liste, crée, modifie et termine les tâches et rappels.
 * Ces changements restent internes à Hwei et sont réversibles : ils s'appliquent sans confirmation.
 */
@Component
@Order(10)
class TaskSpecialist implements Specialist {

    /** Un an : au-delà, un délai relatif est sûrement une erreur du modèle. */
    static final int MAX_MINUTES = 525_600;
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy HH:mm", Locale.FRENCH);

    private final TaskService tasks;
    private final Clock clock;

    TaskSpecialist(TaskService tasks, Clock clock) {
        this.tasks = tasks;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "taches";
    }

    @Override
    public String label() {
        return "Tâches";
    }

    @Override
    public String purpose() {
        return "Gère la liste de tâches et les rappels : ajouter, lister, déplacer une échéance, marquer comme fait.";
    }

    @Override
    public String instructions() {
        return """
                « Rappelle-moi », « préviens-moi » ou « rappel » signifient qu'il faut un RAPPEL (notification), \
                donc remind_at ou remind_in_minutes, pas seulement une échéance. \
                Pour un délai relatif (« dans 10 minutes », « dans 2 heures »), utilise remind_in_minutes ou \
                due_in_minutes : ne calcule jamais l'heure toi-même. \
                Pour un rappel à une heure précise (« rappelle-moi de… à 18 h »), utilise remind_at ; \
                sans heure précise, choisis 9h00 le jour concerné et dis-le. \
                Avant de modifier ou terminer une tâche, retrouve son identifiant avec list_tasks. \
                Si plusieurs tâches correspondent, ne devine pas : liste-les dans ta réponse.""";
    }

    @Override
    public List<AgentTool> tools() {
        return List.of(new ListTasks(), new CreateTask(), new UpdateTask(), new CompleteTask());
    }

    private ZoneId zone() {
        return clock.getZone();
    }

    private String format(TaskView task) {
        var line = new StringBuilder("- [").append(task.id()).append("] ").append(task.title());
        if (task.dueAt() != null) {
            line.append(" | échéance : ").append(DISPLAY.format(task.dueAt().atZone(zone())));
        }
        if (task.remindAt() != null) {
            line.append(" | rappel : ").append(DISPLAY.format(task.remindAt().atZone(zone())));
        }
        if (task.doneAt() != null) {
            line.append(" | faite le ").append(DISPLAY.format(task.doneAt().atZone(zone())));
        }
        if (task.notes() != null) {
            line.append(" | notes : ").append(task.notes().replace('\n', ' '));
        }
        return line.toString();
    }

    /**
     * Date absolue ({@code absolute}) ou relative ({@code relativeMinutes}) : pour « dans 10 minutes »,
     * c'est le serveur qui calcule l'heure, pas le modèle (les petits modèles se trompent souvent).
     */
    private Instant instant(ToolInput input, String absolute, String relativeMinutes) {
        int minutes = input.optionalInt(relativeMinutes, 0, 0, MAX_MINUTES);
        if (minutes > 0) {
            return clock.instant().plusSeconds(minutes * 60L).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        }
        return input.optionalDateTime(absolute, zone()).map(this::toInstant).orElse(null);
    }

    private Instant toInstant(LocalDateTime local) {
        return local.atZone(zone()).toInstant();
    }

    /** Contrairement à Objects.requireNonNullElse, accepte que les deux valeurs soient nulles. */
    private static Instant orElse(Instant value, Instant fallback) {
        return value != null ? value : fallback;
    }

    private TaskView find(ToolInput input) {
        String raw = input.requireString("task_id", 40);
        try {
            return tasks.get(UUID.fromString(raw));
        } catch (IllegalArgumentException e) {
            throw new ToolException("task_id invalide : utilise l'identifiant donné par list_tasks");
        } catch (NotFoundException e) {
            throw new ToolException("Aucune tâche avec l'identifiant " + raw);
        }
    }

    private final class ListTasks implements AgentTool {

        @Override
        public String name() {
            return "list_tasks";
        }

        @Override
        public String description() {
            return "Liste les tâches ouvertes (par défaut) ou terminées, avec leur identifiant, échéance et rappel.";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of(
                    "status", Schemas.enumeration("open (par défaut) ou done", List.of("open", "done")),
                    "limit", Schemas.integer("Nombre maximum de tâches (défaut 50)", 1, 200)), List.of());
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            var filter = "done".equals(input.optionalString("status", 10).orElse("open"))
                    ? TaskService.Filter.DONE : TaskService.Filter.OPEN;
            List<TaskView> list = tasks.list(filter, input.optionalInt("limit", 50, 1, 200));
            if (list.isEmpty()) {
                return filter == TaskService.Filter.DONE ? "Aucune tâche terminée." : "Aucune tâche ouverte.";
            }
            return list.stream().map(TaskSpecialist.this::format).collect(Collectors.joining("\n"));
        }
    }

    private final class CreateTask implements AgentTool {

        @Override
        public String name() {
            return "create_task";
        }

        @Override
        public String description() {
            return "Crée une tâche, éventuellement avec une échéance et un rappel (notification sur le PC).";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of(
                    "title", Schemas.string("Intitulé court de la tâche"),
                    "notes", Schemas.string("Détails facultatifs"),
                    "due_at", Schemas.string("Échéance ISO 8601 facultative, ex. 2026-10-21T18:00"),
                    "due_in_minutes", Schemas.integer("Échéance relative : dans combien de minutes", 1, MAX_MINUTES),
                    "remind_at", Schemas.string("Heure du rappel ISO 8601 facultative"),
                    "remind_in_minutes", Schemas.integer("Rappel relatif : dans combien de minutes (ex. 10)", 1, MAX_MINUTES)),
                    List.of("title"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            Instant remindAt = instant(input, "remind_at", "remind_in_minutes");
            if (remindAt != null && remindAt.isBefore(clock.instant().minusSeconds(60))) {
                throw new ToolException("remind_at est dans le passé");
            }
            TaskView created = tasks.create(new TaskDraft(
                    input.requireString("title", Task.TITLE_MAX),
                    input.optionalString("notes", Task.NOTES_MAX).orElse(null),
                    instant(input, "due_at", "due_in_minutes"),
                    remindAt));
            return "Tâche créée :\n" + format(created);
        }
    }

    private final class UpdateTask implements AgentTool {

        @Override
        public String name() {
            return "update_task";
        }

        @Override
        public String description() {
            return "Modifie une tâche existante. Seuls les champs fournis changent ; "
                    + "clear_due / clear_reminder retirent l'échéance ou le rappel.";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of(
                    "task_id", Schemas.string("Identifiant donné par list_tasks"),
                    "title", Schemas.string("Nouvel intitulé"),
                    "notes", Schemas.string("Nouvelles notes"),
                    "due_at", Schemas.string("Nouvelle échéance ISO 8601"),
                    "due_in_minutes", Schemas.integer("Nouvelle échéance relative, en minutes", 1, MAX_MINUTES),
                    "remind_at", Schemas.string("Nouvelle heure de rappel ISO 8601"),
                    "remind_in_minutes", Schemas.integer("Nouveau rappel relatif, en minutes", 1, MAX_MINUTES),
                    "clear_due", Schemas.bool("Retire l'échéance"),
                    "clear_reminder", Schemas.bool("Retire le rappel")), List.of("task_id"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            TaskView current = find(input);
            Instant due = input.optionalBoolean("clear_due", false) ? null
                    : orElse(instant(input, "due_at", "due_in_minutes"), current.dueAt());
            Instant remind = input.optionalBoolean("clear_reminder", false) ? null
                    : orElse(instant(input, "remind_at", "remind_in_minutes"), current.remindAt());
            TaskView updated = tasks.update(current.id(), new TaskDraft(
                    input.optionalString("title", Task.TITLE_MAX).orElse(current.title()),
                    input.optionalString("notes", Task.NOTES_MAX).orElse(current.notes()),
                    due, remind));
            return "Tâche modifiée :\n" + format(updated);
        }
    }

    private final class CompleteTask implements AgentTool {

        @Override
        public String name() {
            return "complete_task";
        }

        @Override
        public String description() {
            return "Marque une tâche comme faite.";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of("task_id", Schemas.string("Identifiant donné par list_tasks")),
                    List.of("task_id"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            TaskView done = tasks.complete(find(input).id());
            return "Tâche terminée :\n" + format(done);
        }
    }
}
