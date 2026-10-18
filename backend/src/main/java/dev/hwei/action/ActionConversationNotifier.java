package dev.hwei.action;

import dev.hwei.conversation.ConversationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Note dans la conversation le résultat d'une action : l'agent le verra dans l'historique
 * au tour suivant (« le mail a bien été envoyé »).
 */
@Component
class ActionConversationNotifier {

    static final String AGENT = "actions";
    private static final Logger log = LoggerFactory.getLogger(ActionConversationNotifier.class);

    private final ConversationService conversations;

    ActionConversationNotifier(ConversationService conversations) {
        this.conversations = conversations;
    }

    @EventListener
    void on(ActionService.ActionChanged event) {
        PendingActionView action = event.action();
        String text = switch (action.status()) {
            case EXECUTED -> "✅ Action effectuée : " + action.summary() + suffix(action.result());
            case FAILED -> "❌ L'action a échoué : " + action.summary() + suffix(action.result());
            case REJECTED -> "🚫 Action refusée : " + action.summary();
            default -> null;
        };
        if (text == null || action.conversationId() == null || !conversations.exists(action.conversationId())) {
            return;
        }
        try {
            conversations.recordAssistantMessage(action.conversationId(), text, AGENT);
        } catch (RuntimeException e) {
            // Ne doit jamais faire échouer l'action elle-même.
            log.warn("Impossible de noter le résultat de l'action {} dans la conversation", action.id(), e);
        }
    }

    private static String suffix(String result) {
        return result == null || result.isBlank() ? "" : "\n" + result;
    }
}
