package dev.hwei.intent;

import dev.hwei.action.ActionService;
import dev.hwei.action.PendingActionView;
import dev.hwei.assistant.Assistant.Reply;
import dev.hwei.memory.MemoryCategory;
import dev.hwei.memory.MemoryService;
import dev.hwei.pc.PcCatalog;
import dev.hwei.pc.PcSpecialist;
import dev.hwei.task.TaskService;
import dev.hwei.task.TaskService.TaskDraft;
import dev.hwei.task.TaskService.TaskView;
import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** Les intentions rapides de Hwei : rappels, tâches, heure, mémoire, ouverture de projet. */
@Configuration
class Intents {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH);

    private static String when(ZonedDateTime at, ZonedDateTime now) {
        String hour = HOUR.format(at).replace(" 00", "");
        if (at.toLocalDate().equals(now.toLocalDate())) {
            return "à " + hour;
        }
        if (at.toLocalDate().equals(now.toLocalDate().plusDays(1))) {
            return "demain à " + hour;
        }
        return "le " + DAY.format(at) + " à " + hour;
    }

    // ---------------------------------------------------------------- Rappels

    /** « Rappelle-moi de X dans 10 minutes », « Dans une heure, rappelle-moi d'appeler Paul », « … demain à 9 h ». */
    @Bean
    @Order(10)
    QuickIntent reminder(TaskService tasks, Clock clock) {
        String ask = "(?:rappelle[- ]moi|fais[- ]moi penser|pense [àa] me rappeler|n'oublie pas de me rappeler|pr[ée]viens[- ]moi)";
        String link = "(?:\\s+(?:de |d'|qu'il faut |que je dois |que je |pour ))?";
        // Gourmand : « ranger dans le placard dans 10 minutes » garde le dernier « dans » comme délai.
        Pattern delayAfter = Pattern.compile("^" + ask + link + "\\s*(?<what>.+)\\s+dans\\s+(?<delay>.+)$", FLAGS);
        Pattern delayMiddle = Pattern.compile("^" + ask + "\\s+dans\\s+(?<delay>.+?)\\s+(?:de |d')\\s*(?<what>.+)$", FLAGS);
        Pattern delayBefore = Pattern.compile("^dans\\s+(?<delay>.+?)\\s*,?\\s+" + ask + link + "\\s*(?<what>.+)$", FLAGS);
        Pattern clockAfter = Pattern.compile("^" + ask + link + "\\s*(?<what>.+?)\\s+(?<at>(?:(?:demain|apr[èe]s-demain|"
                + "aujourd'hui|ce soir|ce matin|cet apr[èe]s-midi)\\s+)?(?:[àa]|vers)\\s+\\d{1,2}\\s*(?:h|heures?|:)\\s*(?:\\d{2})?)$", FLAGS);
        return (text, request, progress) -> {
            ZonedDateTime now = ZonedDateTime.now(clock);
            String what = null;
            ZonedDateTime at = null;
            for (Pattern pattern : List.of(delayAfter, delayMiddle, delayBefore)) {
                Matcher m = pattern.matcher(text);
                if (m.matches()) {
                    Optional<Duration> delay = Phrases.delay(m.group("delay"));
                    if (delay.isPresent()) {
                        what = m.group("what");
                        at = now.plus(delay.get()).withNano(0);
                        break;
                    }
                }
            }
            if (at == null) {
                Matcher m = clockAfter.matcher(text);
                if (m.matches()) {
                    Optional<ZonedDateTime> clockTime = Phrases.clockTime(m.group("at"), now);
                    if (clockTime.isPresent()) {
                        what = m.group("what");
                        at = clockTime.get();
                    }
                }
            }
            if (at == null || what == null || Phrases.title(what).length() < 2) {
                return Optional.empty();
            }
            String title = Phrases.title(what);
            tasks.create(new TaskDraft(title, null, null, at.toInstant()));
            return Optional.of(new Reply("⏰ C'est noté : je te rappelle « " + title + " » " + when(at, now) + ".",
                    RoutingAssistant.AGENT));
        };
    }

    // ---------------------------------------------------------------- Tâches

    /** « Ajoute la tâche X », « Note : X », « Ajoute X à ma liste ». */
    @Bean
    @Order(20)
    QuickIntent addTask(TaskService tasks) {
        Pattern explicit = Pattern.compile("^(?:ajoute|cr[ée]e|note|mets)\\s+(?:une |la )?t[âa]che\\s*:?\\s*(?<what>.+)$", FLAGS);
        Pattern toList = Pattern.compile("^(?:ajoute|note|mets)\\s+(?<what>.+?)\\s+(?:[àa]|dans)\\s+(?:ma liste|mes t[âa]ches|ma to-?do)$", FLAGS);
        return (text, request, progress) -> {
            for (Pattern pattern : List.of(explicit, toList)) {
                Matcher m = pattern.matcher(text);
                if (m.matches()) {
                    String title = Phrases.title(m.group("what"));
                    if (title.length() < 2) {
                        return Optional.empty();
                    }
                    tasks.create(new TaskDraft(title, null, null, null));
                    return Optional.of(new Reply("✅ Ajouté à tes tâches : « " + title + " ».", RoutingAssistant.AGENT));
                }
            }
            return Optional.empty();
        };
    }

    /** « Mes tâches », « Qu'est-ce que j'ai à faire ? » (sans précision de date, sinon c'est pour l'IA). */
    @Bean
    @Order(30)
    QuickIntent listTasks(TaskService tasks, Clock clock) {
        Pattern pattern = Pattern.compile("^(?:(?:quelles sont|montre(?:[- ]moi)?|liste|affiche|donne[- ]moi)\\s+)?mes t[âa]ches"
                + "|^(?:qu'est[- ]ce que|qu'est ce que) j'ai [àa] faire|^j'ai quoi [àa] faire|^c'est quoi mes t[âa]ches", FLAGS);
        return (text, request, progress) -> {
            String normalized = text.replaceFirst("\\s*\\?$", "");
            if (!pattern.matcher(normalized).find() || normalized.split("\\s+").length > 6) {
                return Optional.empty();
            }
            List<TaskView> open = tasks.list(TaskService.Filter.OPEN, 15);
            if (open.isEmpty()) {
                return Optional.of(new Reply("Rien à faire pour l'instant. 🎉", RoutingAssistant.AGENT));
            }
            ZonedDateTime now = ZonedDateTime.now(clock);
            String list = open.stream().map(t -> {
                String line = "• " + t.title();
                if (t.dueAt() != null) {
                    line += " (" + (t.dueAt().isBefore(now.toInstant()) ? "en retard, " : "")
                            + when(t.dueAt().atZone(now.getZone()), now) + ")";
                } else if (t.remindAt() != null) {
                    line += " (rappel " + when(t.remindAt().atZone(now.getZone()), now) + ")";
                }
                return line;
            }).collect(Collectors.joining("\n"));
            return Optional.of(new Reply("Tu as " + open.size() + " tâche" + (open.size() > 1 ? "s" : "") + " :\n" + list,
                    RoutingAssistant.AGENT));
        };
    }

    /** « J'ai fini X », « C'est fait : X », « Termine la tâche X » — seulement si une seule tâche correspond. */
    @Bean
    @Order(40)
    QuickIntent completeTask(TaskService tasks) {
        Pattern pattern = Pattern.compile("^(?:j'ai (?:fini|termin[ée])|c'est fait\\s*:?|termine la t[âa]che|coche la t[âa]che"
                + "|marque comme fait(?:e)?)\\s+(?:de |d'|la t[âa]che |le |la )?(?<what>.+)$", FLAGS);
        return (text, request, progress) -> {
            Matcher m = pattern.matcher(text);
            if (!m.matches()) {
                return Optional.empty();
            }
            String wanted = Phrases.normalize(m.group("what"));
            if (wanted.length() < 3) {
                return Optional.empty();
            }
            List<TaskView> matches = tasks.list(TaskService.Filter.OPEN, 200).stream()
                    .filter(t -> {
                        String title = Phrases.normalize(t.title());
                        return title.contains(wanted) || wanted.contains(title);
                    })
                    .toList();
            if (matches.size() != 1) {
                return Optional.empty(); // aucune ou plusieurs : l'IA demandera laquelle
            }
            TaskView done = tasks.complete(matches.getFirst().id());
            return Optional.of(new Reply("👏 Bravo, « " + done.title() + " » est terminée.", RoutingAssistant.AGENT));
        };
    }

    // ---------------------------------------------------------------- Divers

    /** « Quelle heure est-il ? », « On est quel jour ? ». */
    @Bean
    @Order(50)
    QuickIntent timeAndDate(Clock clock) {
        Pattern time = Pattern.compile("^(?:quelle heure (?:est[- ]il|il est)|il est quelle heure)\\s*\\??$", FLAGS);
        Pattern date = Pattern.compile("^(?:on est quel jour|quel jour (?:sommes[- ]nous|on est|est[- ]on)"
                + "|quelle est la date(?: d'aujourd'hui)?|on est le combien)\\s*\\??$", FLAGS);
        return (text, request, progress) -> {
            ZonedDateTime now = ZonedDateTime.now(clock);
            if (time.matcher(text).matches()) {
                return Optional.of(new Reply("Il est " + HOUR.format(now).replace(" 00", "") + ".", RoutingAssistant.AGENT));
            }
            if (date.matcher(text).matches()) {
                return Optional.of(new Reply("Nous sommes le " + DAY.format(now) + " " + now.getYear() + ".",
                        RoutingAssistant.AGENT));
            }
            return Optional.empty();
        };
    }

    /** « Retiens que X », « Souviens-toi que X ». */
    @Bean
    @Order(60)
    QuickIntent remember(MemoryService memory) {
        Pattern pattern = Pattern.compile("^(?:retiens|souviens[- ]toi|rappelle[- ]toi|n'oublie pas|m[ée]morise)\\s+que\\s+(?<fact>.+)$", FLAGS);
        return (text, request, progress) -> {
            Matcher m = pattern.matcher(text);
            if (!m.matches()) {
                return Optional.empty();
            }
            String fact = Phrases.title(m.group("fact"));
            if (fact.length() < 4) {
                return Optional.empty();
            }
            memory.remember(fact, MemoryCategory.AUTRE);
            return Optional.of(new Reply("🧠 C'est retenu : « " + fact + " ».", RoutingAssistant.AGENT));
        };
    }

    /** « Ouvre mon projet StagePilot », « Lance le mode dev » : action à confirmer, exécutée par l'appli PC. */
    @Bean
    @Order(70)
    QuickIntent openOnPc(PcCatalog catalog, ActionService actions) {
        Pattern project = Pattern.compile("^(?:ouvre|lance)\\s+(?:le |mon )?projet\\s+(?<name>.+)$", FLAGS);
        Pattern profile = Pattern.compile("^(?:lance|active|d[ée]marre|passe en)\\s+(?:le |mon )?(?<kind>profil|mode)\\s+(?<name>.+)$", FLAGS);
        return (text, request, progress) -> {
            if (catalog.current().updatedAt() == null) {
                return Optional.empty(); // appli PC non connectée : l'IA l'expliquera
            }
            Matcher p = project.matcher(text);
            if (p.matches()) {
                var found = catalog.current().project(p.group("name").strip());
                if (found.isPresent()) {
                    return Optional.of(propose(actions, request.conversationId(), progress, PcSpecialist.OPEN_PROJECT,
                            "Ouvrir le projet « " + found.get().name() + " » dans l'éditeur", Map.of("project", found.get().name())));
                }
            }
            Matcher r = profile.matcher(text);
            if (r.matches()) {
                String name = r.group("name").strip();
                var found = catalog.current().profile(name)
                        .or(() -> catalog.current().profile(r.group("kind") + " " + name));
                if (found.isPresent()) {
                    return Optional.of(propose(actions, request.conversationId(), progress, PcSpecialist.RUN_PROFILE,
                            "Lancer le profil « " + found.get().name() + " »", Map.of("profile", found.get().name())));
                }
            }
            return Optional.empty();
        };
    }

    private static Reply propose(ActionService actions, java.util.UUID conversationId, dev.hwei.assistant.ProgressListener progress,
                                 String kind, String summary, Map<String, Object> payload) {
        PendingActionView action = actions.propose(conversationId, kind, summary, payload);
        progress.onActionProposed(action);
        return new Reply("Je te propose de le faire : confirme dans la carte ci-dessous.", RoutingAssistant.AGENT);
    }
}
