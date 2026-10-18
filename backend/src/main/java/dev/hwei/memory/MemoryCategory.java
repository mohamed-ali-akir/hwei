package dev.hwei.memory;

public enum MemoryCategory {
    PREFERENCE, PERSONNE, PROJET, ETUDES, AUTRE;

    static MemoryCategory parse(String value) {
        if (value == null || value.isBlank()) {
            return AUTRE;
        }
        try {
            return valueOf(value.strip().toUpperCase(java.util.Locale.ROOT).replace("É", "E"));
        } catch (IllegalArgumentException e) {
            return AUTRE;
        }
    }
}
