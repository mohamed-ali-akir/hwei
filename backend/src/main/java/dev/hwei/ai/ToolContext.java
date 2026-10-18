package dev.hwei.ai;

import dev.hwei.assistant.ProgressListener;
import dev.hwei.common.UserFacingException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Contexte d'un traitement, partagé par le chef et les spécialistes qu'il sollicite.
 *
 * @param conversationId conversation d'origine, nulle pour une tâche de fond (brief du matin…)
 * @param calls          appels au modèle encore autorisés pour ce message, tous agents confondus
 */
public record ToolContext(UUID conversationId, ProgressListener progress, CallBudget calls) {

    /** Plafond d'appels au modèle pour un seul message : borne le coût et la durée d'une réponse. */
    public static final int MAX_CALLS_PER_MESSAGE = 24;

    public ToolContext(UUID conversationId, ProgressListener progress) {
        this(conversationId, progress, new CallBudget(MAX_CALLS_PER_MESSAGE));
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
