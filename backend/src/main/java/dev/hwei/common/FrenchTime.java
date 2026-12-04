package dev.hwei.common;

import java.text.Normalizer;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Comprend un moment exprimé en français courant : « dans 10 minutes », « demain matin vers 9h30 »,
 * « vendredi », « ce soir à 8 h », « le 25 octobre à 14 h », « en fin d'après-midi ».
 *
 * <p>Les petits modèles locaux se trompent souvent en calculant des dates ; ils recopient en revanche
 * très bien les mots de l'utilisateur. Le serveur fait donc le calcul. L'analyse est stricte : un texte
 * qui n'est pas entièrement compris renvoie vide, plutôt qu'une date approximative.
 */
public final class FrenchTime {

    private FrenchTime() {
    }

    private static final Map<String, Integer> NUMBERS = Map.ofEntries(
            Map.entry("un", 1), Map.entry("une", 1), Map.entry("deux", 2), Map.entry("trois", 3),
            Map.entry("quatre", 4), Map.entry("cinq", 5), Map.entry("six", 6), Map.entry("sept", 7),
            Map.entry("huit", 8), Map.entry("neuf", 9), Map.entry("dix", 10), Map.entry("douze", 12),
            Map.entry("quinze", 15), Map.entry("vingt", 20), Map.entry("trente", 30),
            Map.entry("quarante", 40), Map.entry("quarante-cinq", 45), Map.entry("cinquante", 50));
    private static final String NUMBER = "(\\d{1,4}|" + String.join("|", NUMBERS.keySet().stream()
            .sorted((a, b) -> b.length() - a.length()).toList()) + ")";

    private static final Map<String, DayOfWeek> WEEKDAYS = Map.of(
            "lundi", DayOfWeek.MONDAY, "mardi", DayOfWeek.TUESDAY, "mercredi", DayOfWeek.WEDNESDAY,
            "jeudi", DayOfWeek.THURSDAY, "vendredi", DayOfWeek.FRIDAY, "samedi", DayOfWeek.SATURDAY,
            "dimanche", DayOfWeek.SUNDAY);
    private static final Map<String, Month> MONTHS = Map.ofEntries(
            Map.entry("janvier", Month.JANUARY), Map.entry("fevrier", Month.FEBRUARY), Map.entry("mars", Month.MARCH),
            Map.entry("avril", Month.APRIL), Map.entry("mai", Month.MAY), Map.entry("juin", Month.JUNE),
            Map.entry("juillet", Month.JULY), Map.entry("aout", Month.AUGUST), Map.entry("septembre", Month.SEPTEMBER),
            Map.entry("octobre", Month.OCTOBER), Map.entry("novembre", Month.NOVEMBER), Map.entry("decembre", Month.DECEMBER));

    /** Moments de la journée et l'heure qu'ils désignent quand aucune heure n'est donnée. */
    private static final Map<String, LocalTime> PARTS = Map.ofEntries(
            Map.entry("matin", LocalTime.of(9, 0)), Map.entry("dans la matinee", LocalTime.of(10, 0)),
            Map.entry("midi", LocalTime.NOON), Map.entry("apres-midi", LocalTime.of(14, 0)),
            Map.entry("en fin d'apres-midi", LocalTime.of(17, 0)), Map.entry("fin d'apres-midi", LocalTime.of(17, 0)),
            Map.entry("soir", LocalTime.of(19, 0)), Map.entry("dans la soiree", LocalTime.of(19, 0)),
            Map.entry("nuit", LocalTime.of(22, 0)));

    private static final Pattern DELAY = Pattern.compile("^dans\\s+(?:environ\\s+)?" + NUMBER
            + "\\s*(minutes?|mins?|mn|heures?|h|jours?)(?:\\s*(?:et\\s*)?(\\d{1,2}|demie?|quart)(?:\\s*(?:minutes?|mins?))?)?$");

    private static final Pattern MOMENT = Pattern.compile("^"
            + "(?:(?<rel>aujourd'hui|demain|apres-demain)|(?<wd>lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)(?<next> prochain)?"
            + "|le (?<dnum>\\d{1,2})(?: (?<month>janvier|fevrier|mars|avril|mai|juin|juillet|aout|septembre|octobre|novembre|decembre))?"
            // Date ISO, suivie ou non de « T » et de l'heure (2026-10-21T18:00) : la forme que les consignes
            // communes (Prompts.COMMON_RULES) demandent pour les dates des outils.
            + "|(?<iso>\\d{4}-\\d{2}-\\d{2})(?:t(?=\\d))?)?"
            + "\\s*(?:(?<this>ce |cet |cette )?(?<part>en fin d'apres-midi|fin d'apres-midi|dans la matinee|dans la soiree"
            + "|apres-midi|matin|midi|soir|nuit))?"
            + "\\s*(?:(?:a|vers|pour|aux alentours de|autour de)\\s+)?"
            + "(?:(?<h>\\d{1,2})\\s*(?:h|heures?|:)\\s*(?<m>\\d{2})?(?::00)?|(?<noon>midi|minuit))?$");

    public static String normalize(String text) {
        String lower = text.toLowerCase(Locale.FRENCH).replace('’', '\'');
        String plain = Normalizer.normalize(lower, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return plain.replaceAll("[,.!?]", " ")
                .replaceAll("\\b(?:genre|environ|a peu pres|disons|plutot|stp|s'il te plait)\\b", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }

    /** Délai seul (« 10 minutes », « une demi-heure »), sans le mot « dans ». */
    public static Optional<Duration> delay(String text) {
        return parseDelay("dans " + normalize(text));
    }

    /** @return le moment désigné, toujours dans le futur, ou vide s'il n'est pas compris avec certitude */
    public static Optional<ZonedDateTime> parse(String text, ZonedDateTime now) {
        String t = normalize(text);
        if (t.isEmpty()) {
            return Optional.empty();
        }
        if (t.startsWith("dans ")) {
            Optional<Duration> delay = parseDelay(t);
            if (delay.isPresent()) {
                return delay.map(d -> now.plus(d).withNano(0));
            }
            // Pas un délai : « dans la matinée », « dans la soirée » sont des moments de la journée (ré-audit, 04/12/2026).
        }
        Matcher m = MOMENT.matcher(t);
        if (!m.matches()) {
            return Optional.empty();
        }
        boolean hasDay = m.group("rel") != null || m.group("wd") != null || m.group("dnum") != null || m.group("iso") != null;
        String part = m.group("part");
        boolean hasHour = m.group("h") != null || m.group("noon") != null;
        if (!hasDay && part == null && !hasHour) {
            return Optional.empty();
        }

        LocalDate date = now.toLocalDate();
        if (m.group("rel") != null) {
            date = switch (m.group("rel")) {
                case "demain" -> date.plusDays(1);
                case "apres-demain" -> date.plusDays(2);
                default -> date;
            };
        } else if (m.group("wd") != null) {
            DayOfWeek day = WEEKDAYS.get(m.group("wd"));
            if (m.group("next") != null) {
                // « mardi prochain » : le mardi de la semaine suivante (usage le plus courant).
                date = date.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).with(TemporalAdjusters.nextOrSame(day));
            } else {
                // « vendredi » : le prochain vendredi ; dit un vendredi, celui de la semaine suivante.
                date = date.with(TemporalAdjusters.next(day));
            }
        } else if (m.group("dnum") != null) {
            int dayOfMonth = Integer.parseInt(m.group("dnum"));
            if (m.group("month") == null) {
                // « le 30 » : le prochain mois qui a un 30, à partir du mois en cours. Avant, plusMonths(1) ramenait
                // « le 30 », dit un 31 janvier, au 28 février (ré-audit, 04/12/2026).
                YearMonth month = YearMonth.from(date);
                if (!month.isValidDay(dayOfMonth) || month.atDay(dayOfMonth).isBefore(date)) {
                    month = month.plusMonths(1);
                }
                for (int i = 0; i < 12 && !month.isValidDay(dayOfMonth); i++) {
                    month = month.plusMonths(1);
                }
                if (!month.isValidDay(dayOfMonth)) {
                    return Optional.empty(); // « le 32 »
                }
                date = month.atDay(dayOfMonth);
            } else {
                try {
                    LocalDate candidate = LocalDate.of(date.getYear(), MONTHS.get(m.group("month")), dayOfMonth);
                    date = candidate.isBefore(date) ? candidate.plusYears(1) : candidate;
                } catch (java.time.DateTimeException e) {
                    return Optional.empty(); // « le 31 février »
                }
            }
        } else if (m.group("iso") != null) {
            try {
                date = LocalDate.parse(m.group("iso"));
            } catch (java.time.format.DateTimeParseException e) {
                return Optional.empty();
            }
        }

        LocalTime time;
        if (m.group("noon") != null) {
            time = "midi".equals(m.group("noon")) ? LocalTime.NOON : LocalTime.MIDNIGHT;
        } else if (m.group("h") != null) {
            int hour = Integer.parseInt(m.group("h"));
            int minute = m.group("m") == null ? 0 : Integer.parseInt(m.group("m"));
            // « ce soir à 8 h » = 20 h ; « cet après-midi à 3 h » = 15 h.
            if (part != null && hour < 12 && (part.contains("soir") || part.contains("apres-midi") || part.equals("nuit") && hour >= 7)) {
                hour += 12;
            }
            if (hour > 23 || minute > 59) {
                return Optional.empty();
            }
            time = LocalTime.of(hour, minute);
        } else if (part != null) {
            time = PARTS.get(part);
        } else {
            time = LocalTime.of(9, 0); // un jour sans heure : le matin
        }

        ZonedDateTime result = date.atTime(time).atZone(now.getZone());
        if (!hasDay && !result.isAfter(now)) {
            if (part != null && m.group("this") != null) {
                return Optional.empty(); // « ce matin à 7 h » alors qu'il est midi : on ne devine pas
            }
            result = result.plusDays(1); // « à 9 h » déjà passé : demain
        }
        return result.isAfter(now) ? Optional.of(result) : Optional.empty();
    }

    private static Optional<Duration> parseDelay(String normalized) {
        switch (normalized) {
            case "dans une demi-heure", "dans une demi heure" -> {
                return Optional.of(Duration.ofMinutes(30));
            }
            case "dans un quart d'heure", "dans un quart d heure" -> {
                return Optional.of(Duration.ofMinutes(15));
            }
            case "dans trois quarts d'heure", "dans trois quart d'heure" -> {
                return Optional.of(Duration.ofMinutes(45));
            }
            default -> {
                // traité plus bas
            }
        }
        Matcher m = DELAY.matcher(normalized);
        if (!m.matches()) {
            return Optional.empty();
        }
        int amount = NUMBERS.containsKey(m.group(1)) ? NUMBERS.get(m.group(1)) : Integer.parseInt(m.group(1));
        String unit = m.group(2);
        Duration duration = unit.startsWith("j") ? Duration.ofDays(amount)
                : unit.startsWith("h") ? Duration.ofHours(amount) : Duration.ofMinutes(amount);
        if (m.group(3) != null) {
            if (!unit.startsWith("h")) {
                return Optional.empty(); // « 10 minutes 30 » : ambigu
            }
            duration = duration.plusMinutes(switch (m.group(3)) {
                case "demi", "demie" -> 30;
                case "quart" -> 15;
                default -> Integer.parseInt(m.group(3));
            });
        }
        if (duration.isZero() || duration.compareTo(Duration.ofDays(366)) > 0) {
            return Optional.empty();
        }
        return Optional.of(duration);
    }
}
