package dev.hwei.assistant;

import dev.hwei.action.PendingActionView;

/** Informe l'interface de ce que fait Hwei pendant qu'il réfléchit. */
public interface ProgressListener {

    ProgressListener NONE = new ProgressListener() {
        @Override
        public void onProgress(String agent, String detail) {
        }

        @Override
        public void onActionProposed(PendingActionView action) {
        }
    };

    /** Un agent commence une étape (ex. : « Agenda : lecture des événements de demain »). */
    void onProgress(String agent, String detail);

    /** Un agent propose une action qui attend la confirmation de l'utilisateur. */
    void onActionProposed(PendingActionView action);

    /**
     * Un outil vient de rendre un contenu externe (mail, agenda). Appelé une fois par message, dès la lecture :
     * la conversation doit en garder la trace même si la réponse échoue ensuite.
     */
    default void onExternalContentRead() {
    }

    /**
     * Vrai quand la demande a dépassé son délai : les agents s'arrêtent avant le prochain appel au modèle
     * au lieu de continuer à travailler (et à coûter) pour une réponse que personne n'attend plus.
     */
    default boolean cancelled() {
        return false;
    }
}
