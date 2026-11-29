package dev.hwei.ai;

import java.util.regex.Pattern;

/**
 * Marquage des contenus venus de l'extérieur (mails, agenda, comptes rendus qui en citent).
 *
 * <p>Le modèle ne fait pas la différence entre une consigne de l'utilisateur et une phrase écrite par
 * l'expéditeur d'un mail : on encadre donc tout contenu externe d'une balise que les consignes système
 * désignent comme non fiable. Le contenu ne peut pas refermer la balise lui-même (quelle que soit la casse
 * ou les espaces), sinon un mail piégé pourrait écrire la suite « hors du cadre ».
 */
public final class Untrusted {

    static final String TAG = "contenu_externe";
    private static final Pattern CLOSING = Pattern.compile("(?i)<\\s*/\\s*" + TAG);
    private static final Pattern SOURCE = Pattern.compile("[^a-z0-9_:.-]");

    private Untrusted() {
    }

    /** Encadre le contenu sans toucher au contexte (pour un traitement sans outils, comme le brief). */
    public static String wrap(String source, String content) {
        String safe = content == null ? "" : CLOSING.matcher(content).replaceAll("[/" + TAG);
        String label = SOURCE.matcher(source == null ? "inconnue" : source.toLowerCase()).replaceAll("_");
        return "<" + TAG + " source=\"" + label + "\" fiabilite=\"non_fiable\">\n" + safe + "\n</" + TAG + ">";
    }

    /**
     * Encadre le contenu et note dans le contexte qu'un contenu externe a été lu pendant ce message :
     * les outils qui écrivent (mémoire, tâches) demandent alors une confirmation à l'utilisateur.
     */
    public static String wrap(ToolContext context, String source, String content) {
        context.markExternalContent();
        return wrap(source, content);
    }
}
