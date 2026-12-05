package dev.hwei.intent;

import dev.hwei.action.ActionService;
import dev.hwei.action.PendingActionView;
import dev.hwei.assistant.Assistant.Reply;
import dev.hwei.common.FrenchTime;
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
    /** « Je dois », « il faut que je »… retirés du titre : « Je dois appeler maman » → « Appeler maman ». */
    private static final Pattern OBLIGATION = Pattern.compile(
            "^(?:je dois|il faut que je|il faudrait que je|faut que je|je vais|je voudrais|j'aimerais)\\s+", FLAGS);
    private static final Pattern TRAILING_DAY = Pattern.compile(
            "\\s+(demain|apr[èe]s-demain|aujourd'hui|ce soir|ce matin|cet apr[èe]s-midi)\\s*$", FLAGS);
    private static final Pattern LEADING_DAY = Pattern.compile(
            "^(?:demain|apr[èe]s-demain|aujourd'hui|ce soir|ce matin|cet apr[èe]s-midi)\\b", FLAGS);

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

    /**
     * « Rappelle-moi de X dans 10 minutes / demain à 9 h / vendredi », « Rappelle-moi demain vers 9h30 de X »,
     * « Demain à 9 h, rappelle-moi de X », « Je dois X ce soir, préviens-moi vers 20 h ».
     * Le moment est compris par {@link FrenchTime} ; s'il ne l'est pas avec certitude, l'IA prend le relais.
     */
    @Bean
    @Order(10)
    QuickIntent reminder(TaskService tasks, Clock clock) {
        String ask = "(?:rappelle[- ]moi|fais[- ]moi penser|pense [àa] me rappeler|pense [àa] me faire|"
                + "n'oublie pas de me rappeler|pr[ée]viens[- ]moi)";
        String askAfter = "(?:rappelle|pr[ée]viens|fais)(?:[- ]le)?[- ]moi(?: penser| y penser)?";
        Pattern askFirst = Pattern.compile("^" + ask + "\\s+(?<rest>.+)$", FLAGS);
        Pattern whenFirst = Pattern.compile("^(?<when>[^,]+?)\\s*,\\s*" + ask + "\\s+(?<what>.+)$", FLAGS);
        Pattern whatFirst = Pattern.compile("^(?<what>[^,]+?)\\s*,\\s*" + askAfter + "\\s+(?<when>.+)$", FLAGS);
        Pattern whenThenWhat = Pattern.compile("^(?<when>.+?)\\s+(?:de |d')\\s*(?<what>.+)$", FLAGS);
        return (text, request, progress) -> {
            ZonedDateTime now = ZonedDateTime.now(clock);
            Optional<Found> found = Optional.empty();
            Matcher m = askFirst.matcher(text);
            if (m.matches()) {
                String rest = m.group("rest");
                // « rappelle-moi demain vers 9h30 de réviser » : le moment d'abord, puis « de … ».
                Matcher w = whenThenWhat.matcher(rest);
                if (w.matches()) {
                    found = FrenchTime.parse(w.group("when"), now).map(at -> new Found(w.group("what"), at));
                }
                if (found.isEmpty()) {
                    found = splitTrailingMoment(LINK.matcher(rest).replaceFirst(""), now);
                }
            }
            if (found.isEmpty()) {
                Matcher w = whenFirst.matcher(text);
                if (w.matches()) {
                    found = FrenchTime.parse(w.group("when"), now)
                            .map(at -> new Found(LINK.matcher(w.group("what")).replaceFirst(""), at));
                }
            }
            if (found.isEmpty()) {
                Matcher w = whatFirst.matcher(text);
                if (w.matches()) {
                    found = withTrailingDay(w.group("what"), w.group("when"), now);
                }
            }
            if (found.isEmpty()) {
                return Optional.empty();
            }
            String title = Phrases.title(OBLIGATION.matcher(found.get().what().strip()).replaceFirst(""));
            if (title.length() < 2) {
                return Optional.empty();
            }
            ZonedDateTime at = found.get().at();
            tasks.create(new TaskDraft(title, null, null, at.toInstant()));
            return Optional.of(new Reply("⏰ C'est noté : je te rappelle « " + title + " » " + when(at, now) + ".",
                    RoutingAssistant.AGENT));
        };
    }

    private record Found(String what, ZonedDateTime at) {
    }

    private static final Pattern LINK = Pattern.compile("^(?:de |d'|qu'il faut que je |qu'il faut |que je dois |que je |pour )", FLAGS);

    /**
     * Cherche la plus longue fin de phrase qui soit un moment : dans « ranger dans le placard dans 10 minutes »,
     * c'est « dans 10 minutes », le premier « dans » faisant partie de la chose à faire.
     */
    private static Optional<Found> splitTrailingMoment(String text, ZonedDateTime now) {
        String[] words = text.strip().split("\\s+");
        for (int i = 1; i < words.length; i++) {
            String when = String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length));
            Optional<ZonedDateTime> at = FrenchTime.parse(when, now);
            if (at.isPresent()) {
                return Optional.of(new Found(String.join(" ", java.util.Arrays.copyOfRange(words, 0, i)), at.get()));
            }
        }
        return Optional.empty();
    }

    /** « Je dois appeler ma mère ce soir, préviens-moi vers 8 h » : « ce soir » précise l'heure du rappel. */
    private static Optional<Found> withTrailingDay(String what, String when, ZonedDateTime now) {
        Matcher day = TRAILING_DAY.matcher(what);
        if (day.find() && !LEADING_DAY.matcher(when).find()) {
            Optional<ZonedDateTime> combined = FrenchTime.parse(day.group(1) + " " + when, now);
            if (combined.isPresent()) {
                return Optional.of(new Found(what.substring(0, day.start()), combined.get()));
            }
        }
        return FrenchTime.parse(when, now).map(at -> new Found(what, at));
    }

    // ---------------------------------------------------------------- Tâches

    /** « Ajoute la tâche X », « Note : X », « Ajoute X à ma liste ». */
    @Bean
    @Order(20)
    QuickIntent addTask(TaskService tasks) {
        Pattern explicit = Pattern.compile("^(?:ajoute|cr[ée]e|note|mets)\\s+(?:une |la )?t[âa]che\\s*:?\\s*(?<what>.+)$", FLAGS);
        Pattern noteThat = Pattern.compile("^(?:note|retiens|pense [àa] noter)\\s+(?:qu'il faut que je |que je dois |qu'il faut |de |d')\\s*(?<what>.+)$", FLAGS);
        Pattern toList = Pattern.compile("^(?:ajoute|note|mets)\\s+(?<what>.+?)\\s+(?:[àa]|dans)\\s+(?:ma liste|mes t[âa]ches|ma to-?do)$", FLAGS);
        return (text, request, progress) -> {
            for (Pattern pattern : List.of(explicit, noteThat, toList)) {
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

    /** Nombre de tâches listées au plus par la réponse rapide. */
    static final int SHOWN_TASKS = 15;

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
            // Une de plus que ce qui est affiché : on sait s'il en reste d'autres sans tout compter.
            List<TaskView> fetched = tasks.list(TaskService.Filter.OPEN, SHOWN_TASKS + 1);
            boolean more = fetched.size() > SHOWN_TASKS;
            List<TaskView> open = more ? fetched.subList(0, SHOWN_TASKS) : fetched;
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
            String intro = more ? "Tu as plus de " + SHOWN_TASKS + " tâches, voici les " + SHOWN_TASKS + " premières :"
                    : "Tu as " + open.size() + " tâche" + (open.size() > 1 ? "s" : "") + " :";
            return Optional.of(new Reply(intro + "\n" + list, RoutingAssistant.AGENT));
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
