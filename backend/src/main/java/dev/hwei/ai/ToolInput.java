package dev.hwei.ai;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Paramètres d'un appel d'outil, avec des accesseurs qui valident.
 * Le modèle peut se tromper de type ou oublier un champ : on répond par une {@link ToolException} claire.
 */
public final class ToolInput {

    private final Map<String, Object> values;

    public ToolInput(Map<String, Object> values) {
        this.values = values == null ? Map.of() : values;
    }

    public String requireString(String name, int maxLength) {
        return optionalString(name, maxLength)
                .orElseThrow(() -> new ToolException("Le paramètre « " + name + " » est obligatoire"));
    }

    public Optional<String> optionalString(String name, int maxLength) {
        Object value = values.get(name);
        if (value == null) {
            return Optional.empty();
        }
        if (!(value instanceof String s)) {
            throw new ToolException("Le paramètre « " + name + " » doit être une chaîne");
        }
        String stripped = s.strip();
        if (stripped.isEmpty()) {
            return Optional.empty();
        }
        if (stripped.length() > maxLength) {
            throw new ToolException("Le paramètre « " + name + " » dépasse " + maxLength + " caractères");
        }
        return Optional.of(stripped);
    }

    public int optionalInt(String name, int defaultValue, int min, int max) {
        Object value = values.get(name);
        if (value == null) {
            return defaultValue;
        }
        if (!(value instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())) {
            throw new ToolException("Le paramètre « " + name + " » doit être un entier");
        }
        long v = n.longValue();
        if (v < min || v > max) {
            throw new ToolException("Le paramètre « " + name + " » doit être entre " + min + " et " + max);
        }
        return (int) v;
    }

    public boolean optionalBoolean(String name, boolean defaultValue) {
        Object value = values.get(name);
        if (value == null) {
            return defaultValue;
        }
        if (!(value instanceof Boolean b)) {
            throw new ToolException("Le paramètre « " + name + " » doit être un booléen");
        }
        return b;
    }

    public List<String> optionalStringList(String name, int maxItems, int maxLength) {
        Object value = values.get(name);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw new ToolException("Le paramètre « " + name + " » doit être une liste");
        }
        if (list.size() > maxItems) {
            throw new ToolException("Le paramètre « " + name + " » contient plus de " + maxItems + " éléments");
        }
        return list.stream().map(item -> {
            if (!(item instanceof String s) || s.isBlank() || s.length() > maxLength) {
                throw new ToolException("Le paramètre « " + name + " » contient une valeur invalide");
            }
            return s.strip();
        }).toList();
    }

    /** Date-heure ISO 8601, avec ou sans fuseau (ex. {@code 2026-10-21T18:00} ou {@code 2026-10-21T18:00+02:00}). */
    public Optional<LocalDateTime> optionalDateTime(String name, java.time.ZoneId zone) {
        return optionalString(name, 40).map(text -> {
            try {
                return OffsetDateTime.parse(text).atZoneSameInstant(zone).toLocalDateTime();
            } catch (DateTimeParseException e) {
                try {
                    return LocalDateTime.parse(text);
                } catch (DateTimeParseException e2) {
                    throw new ToolException("« " + name + " » doit être une date-heure ISO 8601 (ex. 2026-10-21T18:00)");
                }
            }
        });
    }

    /**
     * Date ISO 8601 ; une date-heure est aussi acceptée et donne son jour (les petits modèles envoient souvent
     * « 2026-10-21T00:00 » pour un événement sur la journée entière). Avant, elle était refusée
     * et le repli prévu par l'agenda ne pouvait jamais servir (ré-audit, 04/12/2026).
     */
    public Optional<LocalDate> optionalDate(String name) {
        return optionalString(name, 40).map(text -> {
            try {
                return LocalDate.parse(text);
            } catch (DateTimeParseException e) {
                try {
                    return OffsetDateTime.parse(text).toLocalDate();
                } catch (DateTimeParseException e2) {
                    try {
                        return LocalDateTime.parse(text).toLocalDate();
                    } catch (DateTimeParseException e3) {
                        throw new ToolException("« " + name + " » doit être une date ISO 8601 (ex. 2026-10-21)");
                    }
                }
            }
        });
    }

    public Map<String, Object> raw() {
        return values;
    }
}
