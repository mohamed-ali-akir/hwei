package dev.hwei.assistant;

import dev.hwei.conversation.ConversationService.HistoryEntry;
import java.util.List;
import java.util.UUID;

/** Ce qui répond à l'utilisateur : l'agent chef quand l'IA est configurée, un mode dégradé sinon. */
public interface Assistant {

    Reply respond(Request request, ProgressListener progress);

    /**
     * @param history               les échanges précédents, sans le message en cours
     * @param externalContentRead   vrai si un message précédent de la conversation a lu un contenu externe :
     *                              une consigne piégée recopiée dans une réponse est alors dans {@code history}
     */
    record Request(UUID conversationId, List<HistoryEntry> history, String message, boolean externalContentRead) {

        public Request(UUID conversationId, List<HistoryEntry> history, String message) {
            this(conversationId, history, message, false);
        }
    }

    /**
     * @param externalContentRead vrai si un contenu externe (mail, agenda) a été lu pour produire la réponse
     */
    record Reply(String text, String agent, boolean externalContentRead) {

        public Reply(String text, String agent) {
            this(text, agent, false);
        }
    }
}
