package dev.hwei.action;

import java.util.Map;

/**
 * Un type d'action que les agents peuvent proposer. Chaque intégration (agenda, mails, PC…)
 * déclare ses propres handlers ; le service des actions les découvre automatiquement.
 */
public interface ActionHandler {

    /** Identifiant stable, ex. {@code calendar.create_event}. */
    String kind();

    ActionExecutor executor();

    /**
     * Exécute l'action côté serveur et renvoie un compte rendu lisible.
     * Jamais appelé pour les actions {@link ActionExecutor#DESKTOP}.
     *
     * @throws Exception toute erreur est enregistrée comme échec de l'action
     */
    default String execute(Map<String, Object> payload) throws Exception {
        throw new UnsupportedOperationException(kind() + " est exécutée par l'appli PC");
    }
}
