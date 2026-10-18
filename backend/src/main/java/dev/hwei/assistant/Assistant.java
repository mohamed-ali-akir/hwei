package dev.hwei.assistant;

import dev.hwei.conversation.ConversationService.HistoryEntry;
import java.util.List;
import java.util.UUID;

/** Ce qui répond à l'utilisateur : l'agent chef quand l'IA est configurée, un mode dégradé sinon. */
public interface Assistant {

    Reply respond(Request request, ProgressListener progress);

    /**
     * @param history les échanges précédents, sans le message en cours
     */
    record Request(UUID conversationId, List<HistoryEntry> history, String message) {
    }

    record Reply(String text, String agent) {
    }
}
