package dev.hwei.task;

import dev.hwei.action.ActionService;
import dev.hwei.action.PendingActionView;
import dev.hwei.ai.AgentTool;
import dev.hwei.ai.Schemas;
import dev.hwei.ai.Specialist;
import dev.hwei.ai.ToolContext;
import dev.hwei.ai.ToolException;
import dev.hwei.ai.ToolInput;
import dev.hwei.common.FrenchTime;
import dev.hwei.common.NotFoundException;
import dev.hwei.task.TaskService.TaskDraft;
import dev.hwei.task.TaskService.TaskView;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Agent « Tâches » : liste, crée, modifie et termine les tâches et rappels.
 * Ces changements restent internes à Hwei et sont réversibles : ils s'appliquent sans confirmation,
 * sauf si un contenu externe (mail, agenda) a été lu pendant le message. Une consigne cachée dans un mail
 * pourrait sinon créer un rappel piégé ou fermer des tâches : le changement devient alors une proposition.
 */
@Component
@Order(10)
class TaskSpecialist implements Specialist {

    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy HH:mm", Locale.FRENCH);

    private final TaskService tasks;
    private final ActionService actions;
    private final Clock clock;

    TaskSpecialist(TaskService tasks, ActionService actions, Clock clock) {
        this.tasks = tasks;
        this.actions = actions;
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
                Noter, ajouter, penser à quelque chose : crée la tâche tout de suite avec create_task, sans \
                demander de confirmation ni lister d'abord (elle reste modifiable). \
                Si l'utilisateur donne un moment, mets-le dans « when » : il sera notifié à ce moment. \
                Ne calcule jamais une date ni une heure : recopie ses mots exacts (« dans 10 minutes », \
                « ce soir vers 20 h », « vendredi », « en fin d'après-midi »). \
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
     * Le modèle recopie les mots de l'utilisateur (« demain vers 9h30 ») et c'est le serveur qui calcule
     * la date : les petits modèles locaux se trompent souvent en arithmétique d'heures.
     */
    private Instant when(ToolInput input, String field) {
        return input.optionalString(field, 120)
                .map(text -> FrenchTime.parse(text, ZonedDateTime.now(clock)).orElseThrow(() -> new ToolException(
                        "Je ne comprends pas « " + text + " » comme moment. Recopie les mots de l'utilisateur, "
                                + "par exemple « dans 10 minutes », « demain à 18 h », « vendredi ».")))
                .map(ZonedDateTime::toInstant)
                .orElse(null);
    }

    /** Applique le changement tout de suite, ou le propose si un contenu externe a été lu pendant ce message. */
    private String applyOrPropose(ToolContext context, String kind, String summary, Map<String, Object> payload,
                                  java.util.function.Supplier<String> apply) {
        if (!context.externalContentRead()) {
            return apply.get();
        }
        PendingActionView action = actions.propose(context.conversationId(), kind, summary, payload);
        context.progress().onActionProposed(action);
        return "Un contenu externe a été lu dans ce message : proposition créée (" + action.id()
                + "), en attente de confirmation par l'utilisateur.";
    }

    private static Map<String, Object> payload(UUID taskId, TaskDraft draft) {
        var payload = new LinkedHashMap<String, Object>();
        if (taskId != null) {
            payload.put("taskId", taskId.toString());
        }
        payload.put("title", draft.title());
        payload.put("notes", draft.notes());
        payload.put("dueAt", draft.dueAt() == null ? null : draft.dueAt().toString());
        payload.put("remindAt", draft.remindAt() == null ? null : draft.remindAt().toString());
        return payload;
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
                    "when", Schemas.string("Quand, avec les mots exacts de l'utilisateur (ex. « dans 10 minutes », "
                            + "« ce soir vers 20 h », « vendredi »). L'utilisateur sera notifié à ce moment.")),
                    List.of("title"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            // Une tâche datée est à la fois une échéance et un rappel : un seul champ, une décision de moins
            // pour le modèle (les petits modèles confondaient les deux et oubliaient la notification).
            Instant at = when(input, "when");
            var draft = new TaskDraft(
                    input.requireString("title", Task.TITLE_MAX),
                    input.optionalString("notes", Task.NOTES_MAX).orElse(null),
                    at, at);
            return applyOrPropose(context, TaskActions.CREATE, "Créer la tâche « " + draft.title() + " »",
                    payload(null, draft), () -> "Tâche créée :\n" + format(tasks.create(draft)));
        }
    }

    private final class UpdateTask implements AgentTool {

        @Override
        public String name() {
            return "update_task";
        }

        @Override
        public String description() {
            return "Modifie une tâche existante. Seuls les champs fournis changent ; clear_when retire la date.";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.ofEntries(
                    Map.entry("task_id", Schemas.string("Identifiant donné par list_tasks")),
                    Map.entry("title", Schemas.string("Nouvel intitulé")),
                    Map.entry("notes", Schemas.string("Nouvelles notes")),
                    Map.entry("when", Schemas.string("Nouveau moment, avec les mots exacts de l'utilisateur")),
                    Map.entry("clear_when", Schemas.bool("Retire la date et le rappel"))), List.of("task_id"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            TaskView current = find(input);
            boolean clear = input.optionalBoolean("clear_when", false);
            Instant at = clear ? null : when(input, "when");
            Instant due = clear ? null : orElse(at, current.dueAt());
            Instant remind = clear ? null : orElse(at, current.remindAt());
            var draft = new TaskDraft(
                    input.optionalString("title", Task.TITLE_MAX).orElse(current.title()),
                    input.optionalString("notes", Task.NOTES_MAX).orElse(current.notes()),
                    due, remind);
            return applyOrPropose(context, TaskActions.UPDATE, "Modifier la tâche « " + current.title() + " »",
                    payload(current.id(), draft),
                    () -> "Tâche modifiée :\n" + format(tasks.update(current.id(), draft)));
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
            TaskView current = find(input);
            return applyOrPropose(context, TaskActions.COMPLETE, "Marquer comme faite : « " + current.title() + " »",
                    Map.of("taskId", current.id().toString()),
                    () -> "Tâche terminée :\n" + format(tasks.complete(current.id())));
        }
    }
}
