package dev.hwei.common;

/** Aides pour les journaux. */
public final class Logs {

    /** Longueur maximale d'un corps de réponse recopié dans les journaux. */
    public static final int MAX_BODY = 500;

    private Logs() {
    }

    /**
     * Raccourcit un corps de réponse d'erreur avant de le journaliser : une réponse peut faire plusieurs
     * mégaoctets ou recopier une partie de la requête (contenu d'un mail, conversation).
     */
    public static String body(String body) {
        if (body == null) {
            return "";
        }
        String oneLine = body.replaceAll("[\\r\\n]+", " ").strip();
        return oneLine.length() <= MAX_BODY ? oneLine
                : oneLine.substring(0, MAX_BODY) + "… (" + oneLine.length() + " caractères)";
    }
}
