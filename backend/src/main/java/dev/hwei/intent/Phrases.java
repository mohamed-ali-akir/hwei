package dev.hwei.intent;

import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Analyse des tournures françaises du quotidien : délais (« dans 10 minutes », « dans une demi-heure »)
 * et heures (« demain à 18 h 30 »). Tout ce qui n'est pas compris avec certitude renvoie vide :
 * la demande passe alors à l'IA plutôt que d'être mal interprétée.
 */
final class Phrases {

    private Phrases() {
    }

    private static final Map<String, Integer> NUMBERS = Map.ofEntries(
            Map.entry("un", 1), Map.entry("une", 1), Map.entry("deux", 2), Map.entry("trois", 3),
            Map.entry("quatre", 4), Map.entry("cinq", 5), Map.entry("six", 6), Map.entry("sept", 7),
            Map.entry("huit", 8), Map.entry("neuf", 9), Map.entry("dix", 10), Map.entry("douze", 12),
            Map.entry("quinze", 15), Map.entry("vingt", 20), Map.entry("trente", 30),
            Map.entry("quarante", 40), Map.entry("quarante-cinq", 45), Map.entry("cinquante", 50));

    private static final String NUMBER = "(\\d{1,4}|" + String.join("|", NUMBERS.keySet().stream()
            .sorted((a, b) -> b.length() - a.length()).toList()) + ")";

    private static final Pattern DELAY = Pattern.compile(
            "^" + NUMBER + "\\s*(minutes?|mins?|mn|m|heures?|h)(?:\\s*(?:et\\s*)?(\\d{1,2}|demie?|quart)(?:\\s*(?:minutes?|mins?))?)?$");
    private static final Pattern CLOCK = Pattern.compile(
            "^(?:(demain|apres-demain|aujourd'hui|ce soir|ce matin|cet apres-midi)\\s+)?(?:a|vers)\\s+(\\d{1,2})\\s*(?:h|heures?|:)\\s*(\\d{2})?$");

    /** Minuscules, sans accents, apostrophes droites, espaces simples. */
    static String normalize(String text) {
        String lower = text.toLowerCase(Locale.FRENCH).replace('’', '\'').replace('`', '\'');
        String noAccents = Normalizer.normalize(lower, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return noAccents.replaceAll("\\s+", " ").strip();
    }

    /** Supprime « Hwei, », « Hey Hwei » et la ponctuation finale. */
    static String clean(String text) {
        return text.strip()
                .replaceFirst("(?iu)^(?:hey|h[ée]|ok|dis)?\\s*hwei\\s*[,:!.-]?\\s*", "")
                .replaceFirst("[\\s.!]+$", "")
                .strip();
    }

    /** « 10 minutes », « une heure », « 1 h 30 », « une demi-heure », « un quart d'heure ». */
    static Optional<Duration> delay(String raw) {
        String text = normalize(raw).replaceFirst("[.!?]+$", "").strip();
        switch (text) {
            case "une demi-heure", "une demi heure", "1/2 heure" -> {
                return Optional.of(Duration.ofMinutes(30));
            }
            case "un quart d'heure", "un quart d heure" -> {
                return Optional.of(Duration.ofMinutes(15));
            }
            case "trois quarts d'heure", "trois quart d'heure" -> {
                return Optional.of(Duration.ofMinutes(45));
            }
            default -> {
                // traité plus bas
            }
        }
        Matcher m = DELAY.matcher(text);
        if (!m.matches()) {
            return Optional.empty();
        }
        int amount = number(m.group(1));
        boolean hours = m.group(2).startsWith("h");
        Duration duration = hours ? Duration.ofHours(amount) : Duration.ofMinutes(amount);
        if (m.group(3) != null) {
            if (!hours) {
                return Optional.empty(); // « 10 minutes 30 » : ambigu
            }
            duration = duration.plusMinutes(switch (m.group(3)) {
                case "demi", "demie" -> 30;
                case "quart" -> 15;
                default -> Integer.parseInt(m.group(3));
            });
        }
        if (duration.isZero() || duration.compareTo(Duration.ofDays(7)) > 0) {
            return Optional.empty();
        }
        return Optional.of(duration);
    }

    /**
     * « à 18 h », « demain à 9h30 », « ce soir vers 20 h ». Sans jour précisé, l'heure est aujourd'hui
     * si elle n'est pas passée, sinon demain.
     */
    static Optional<ZonedDateTime> clockTime(String raw, ZonedDateTime now) {
        Matcher m = CLOCK.matcher(normalize(raw).replaceFirst("[.!?]+$", "").strip());
        if (!m.matches()) {
            return Optional.empty();
        }
        int hour = Integer.parseInt(m.group(2));
        int minute = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
        String day = m.group(1);
        if ("ce soir".equals(day) && hour < 12) {
            hour += 12; // « ce soir à 8 h » = 20 h
        }
        if ("cet apres-midi".equals(day) && hour < 12) {
            hour += 12;
        }
        if (hour > 23 || minute > 59) {
            return Optional.empty();
        }
        LocalDate date = now.toLocalDate();
        if ("demain".equals(day)) {
            date = date.plusDays(1);
        } else if ("apres-demain".equals(day)) {
            date = date.plusDays(2);
        }
        ZonedDateTime result = date.atTime(LocalTime.of(hour, minute)).atZone(now.getZone());
        if (day == null && !result.isAfter(now)) {
            result = result.plusDays(1);
        }
        if (!result.isAfter(now)) {
            return Optional.empty(); // « ce matin à 7 h » alors qu'il est midi
        }
        return Optional.of(result);
    }

    private static int number(String text) {
        Integer word = NUMBERS.get(text);
        return word != null ? word : Integer.parseInt(text);
    }

    /** Première lettre en majuscule, ponctuation finale retirée. */
    static String title(String text) {
        String t = text.strip().replaceFirst("[\\s.!,;:]+$", "").strip();
        if (t.isEmpty()) {
            return t;
        }
        return t.substring(0, 1).toUpperCase(Locale.FRENCH) + t.substring(1);
    }

    /** Une demande composée (« … et envoie un mail ») doit aller à l'IA, qui sait tout traiter. */
    static boolean isCompound(String text) {
        return Pattern.compile("\\s(?:et|puis|ensuite)\\s+(?:aussi\\s+)?(?:envoie|ajoute|ouvre|rappelle|cree|crée|"
                + "programme|lance|supprime|ecris|écris|reponds|réponds|mets|note|cherche|lis)\\b",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).find();
    }
}
