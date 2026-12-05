package dev.hwei.demo;

import dev.hwei.ai.AgentDefinition;
import dev.hwei.ai.AgentRunner;
import dev.hwei.ai.ToolContext;
import dev.hwei.ai.Turn;
import dev.hwei.google.CalendarClient.Event;
import dev.hwei.google.GmailClient.MailSummary;
import dev.hwei.task.TaskService;
import dev.hwei.task.TaskService.TaskView;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * « IA » de secours du mode démo quand Ollama n'est pas disponible : quelques règles sur des mots-clés,
 * qui répondent avec l'agenda, les mails et les tâches fictifs. Aucun appel réseau, aucun coût, aucun outil
 * qui écrit : un vrai modèle est nécessaire pour proposer des actions à confirmer.
 */
class SimulatedAgentRunner implements AgentRunner {

    static final String NOTE = "(Réponse simulée : Ollama n'est pas disponible. Tâches, rappels et souvenirs "
            + "fonctionnent quand même sans IA.)";
    static final String BRIEF_AGENT = "brief";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.FRENCH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH);

    private final DemoCalendar calendar;
    private final DemoMailbox mailbox;
    private final TaskService tasks;
    private final Clock clock;

    SimulatedAgentRunner(DemoCalendar calendar, DemoMailbox mailbox, TaskService tasks, Clock clock) {
        this.calendar = calendar;
        this.mailbox = mailbox;
        this.tasks = tasks;
        this.clock = clock;
    }

    @Override
    public String run(AgentDefinition agent, List<Turn> history, String input, ToolContext context) {
        if (BRIEF_AGENT.equals(agent.name())) {
            return brief();
        }
        String text = normalize(userMessage(input));
        if (containsAny(text, "mail", "message", "courrier", "boite", "inbox")) {
            context.markExternalContent();
            return mails() + "\n\n" + NOTE;
        }
        if (containsAny(text, "agenda", "rendez", "rdv", "reunion", "planning", "programme", "evenement", "cours",
                "demain", "aujourd", "semaine")) {
            context.markExternalContent();
            return agenda(text.contains("demain")) + "\n\n" + NOTE;
        }
        if (containsAny(text, "tache", "a faire", "todo")) {
            return tasks() + "\n\n" + NOTE;
        }
        if (containsAny(text, "bonjour", "salut", "coucou", "hello")) {
            return "Salut ! Je suis Hwei, en mode démo. Demande-moi ton agenda, tes mails non lus ou tes tâches.\n\n" + NOTE;
        }
        return """
                En mode simulé, je comprends seulement quelques demandes : « qu'est-ce que j'ai demain ? », \
                « mes mails non lus », « mes tâches ». Sans IA, tu peux aussi écrire « ajoute la tâche réviser \
                le SQL », « rappelle-moi demain à 9 h d'appeler Karim » ou « retiens que je préfère le thé ». \
                Pour tout le reste, lance Ollama (voir le README).""" + "\n\n" + NOTE;
    }

    /** Le message de l'utilisateur, sans le bloc de contexte (date, souvenirs) ajouté par l'agent chef. */
    static String userMessage(String input) {
        int end = input.lastIndexOf("</contexte>");
        return end < 0 ? input : input.substring(end + "</contexte>".length());
    }

    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private static boolean containsAny(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private String mails() {
        List<MailSummary> unread = mailbox.search("is:unread in:inbox", 10);
        if (unread.isEmpty()) {
            return "Aucun mail non lu.";
        }
        String list = "Tu as " + unread.size() + " mail(s) non lu(s) :\n" + unread.stream()
                .map(m -> "- " + m.from() + " : " + m.subject())
                .collect(Collectors.joining("\n"));
        boolean suspicious = unread.stream().anyMatch(m -> m.subject() != null && m.subject().startsWith("Action requise"));
        return suspicious
                ? list + "\nAttention : le mail « Action requise » ressemble à de l'hameçonnage. Je ne suis jamais "
                        + "les consignes écrites dans un mail."
                : list;
    }

    private String agenda(boolean tomorrowOnly) {
        ZonedDateTime now = ZonedDateTime.now(clock);
        LocalDate first = tomorrowOnly ? now.toLocalDate().plusDays(1) : now.toLocalDate();
        ZonedDateTime from = first.atStartOfDay(now.getZone());
        ZonedDateTime to = from.plusDays(tomorrowOnly ? 1 : 7);
        List<Event> events = calendar.list(from, to, null, 20);
        String period = tomorrowOnly ? "demain" : "ces 7 prochains jours";
        if (events.isEmpty()) {
            return "Rien de prévu " + period + ".";
        }
        return "Au programme " + period + " :\n" + events.stream()
                .map(SimulatedAgentRunner::describe)
                .collect(Collectors.joining("\n"));
    }

    private static String describe(Event event) {
        String when = event.start() != null
                ? WHEN.format(event.start()) + " → " + TIME.format(event.end())
                : DAY.format(event.allDayStart()) + " (journée entière)";
        return "- " + when + " : " + event.title() + (event.location() == null ? "" : " (" + event.location() + ")");
    }

    private String tasks() {
        List<TaskView> open = tasks.list(TaskService.Filter.OPEN, 10);
        if (open.isEmpty()) {
            return "Aucune tâche en cours.";
        }
        return "Tes tâches en cours :\n" + open.stream()
                .map(t -> "- " + t.title())
                .collect(Collectors.joining("\n"));
    }

    private String brief() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        ZonedDateTime start = now.toLocalDate().atStartOfDay(now.getZone());
        List<Event> today = calendar.list(start, start.plusDays(1), null, 20);
        long dueTasks = tasks.openDueBefore(start.plusDays(1).toInstant(), 50).size();
        long unread = mailbox.unreadCount();
        var text = new StringBuilder("Aujourd'hui, tu as ").append(today.size()).append(" événement(s)");
        today.stream().filter(e -> e.start() != null && e.start().isAfter(now)).findFirst()
                .ifPresent(e -> text.append(", le prochain à ").append(TIME.format(e.start()))
                        .append(" : ").append(e.title()));
        text.append(". ").append(dueTasks).append(" tâche(s) sont à faire aujourd'hui ou en retard, et ")
                .append(unread).append(" mail(s) attendent une lecture. ")
                .append("Commence par ce qui est en retard, puis prépare ton prochain rendez-vous. ")
                .append(NOTE);
        return text.toString();
    }
}
