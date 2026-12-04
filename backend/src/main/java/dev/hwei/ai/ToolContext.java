package dev.hwei.ai;

import dev.hwei.assistant.ProgressListener;
import dev.hwei.common.UserFacingException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Contexte d'un traitement, partagé par le chef et les spécialistes qu'il sollicite.
 *
 * @param conversationId conversation d'origine, nulle pour une tâche de fond (brief du matin…)
 * @param calls          appels au modèle encore autorisés pour ce message, tous agents confondus
 * @param external       passe à vrai dès qu'un outil a rendu un contenu externe (mail, agenda) pendant ce message
 */
public record ToolContext(UUID conversationId, ProgressListener progress, CallBudget calls, AtomicBoolean external) {

    /** Plafond d'appels au modèle pour un seul message : borne le coût et la durée d'une réponse. */
    public static final int MAX_CALLS_PER_MESSAGE = 24;

    public ToolContext(UUID conversationId, ProgressListener progress) {
        this(conversationId, progress, new CallBudget(MAX_CALLS_PER_MESSAGE), new AtomicBoolean());
    }

    /**
     * À appeler avant chaque appel au modèle : arrête le travail si la demande a expiré, puis décompte
     * un appel du plafond.
     *
     * @throws UserFacingException si la demande a expiré ou si le plafond est atteint
     */
    public void beforeModelCall() {
        if (progress.cancelled()) {
            throw new UserFacingException("Délai dépassé : la demande a été arrêtée. Essaie de la découper.");
        }
        calls.acquire();
    }

    /** Appelé par {@link Untrusted#wrap(ToolContext, String, String)}. */
    public void markExternalContent() {
        if (!external.getAndSet(true)) {
            progress.onExternalContentRead();
        }
    }

    /**
     * Vrai si un contenu externe a été lu pendant ce message, par le chef ou un spécialiste : une consigne
     * cachée dans un mail a pu orienter la suite, donc les écritures passent par une confirmation.
     */
    public boolean externalContentRead() {
        return external.get();
    }

    public static ToolContext background() {
        return new ToolContext(null, ProgressListener.NONE);
    }

    /** Compteur partagé et sûr entre threads. */
    public static final class CallBudget {

        private final AtomicInteger remaining;

        public CallBudget(int max) {
            this.remaining = new AtomicInteger(max);
        }

        /** @throws UserFacingException quand le plafond est atteint */
        void acquire() {
            if (remaining.getAndDecrement() <= 0) {
                throw new UserFacingException(
                        "Cette demande nécessite trop d'étapes. Essaie de la découper en plusieurs messages.");
            }
        }

        public int remaining() {
            return Math.max(remaining.get(), 0);
        }
    }
}
