package dev.hwei.chat;

import dev.hwei.action.PendingActionView;
import dev.hwei.assistant.Assistant;
import dev.hwei.assistant.ProgressListener;
import dev.hwei.common.ConflictException;
import dev.hwei.common.UserFacingException;
import dev.hwei.config.HweiProperties;
import dev.hwei.conversation.ConversationService;
import dev.hwei.conversation.ConversationService.ConversationView;
import dev.hwei.conversation.ConversationService.HistoryEntry;
import dev.hwei.conversation.ConversationService.MessageView;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Orchestre un échange : enregistre le message, fait travailler l'assistant sur un thread virtuel
 * et pousse l'avancement au client en SSE. La réponse est enregistrée même si le client se déconnecte.
 */
@Service
class ChatService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ConversationService conversations;
    private final Assistant assistant;
    private final Duration timeout;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /** Une seule réponse en cours par conversation : évite des réponses entremêlées. */
    private final Set<UUID> busyConversations = ConcurrentHashMap.newKeySet();

    ChatService(ConversationService conversations, Assistant assistant, HweiProperties properties) {
        this.conversations = conversations;
        this.assistant = assistant;
        // Un tour peut enchaîner plusieurs appels au modèle (chef puis spécialistes).
        this.timeout = properties.ai().requestTimeout().multipliedBy(4);
    }

    SseEmitter send(UUID conversationId, String message) {
        if (conversationId != null && !busyConversations.add(conversationId)) {
            throw new ConflictException("Hwei répond déjà dans cette conversation");
        }
        UUID lockedId = conversationId;
        try {
            List<HistoryEntry> history = conversationId == null ? List.of() : conversations.recentHistory(conversationId);
            boolean externalContentRead = conversationId != null && conversations.externalContentRead(conversationId);
            ConversationView conversation = conversations.recordUserMessage(conversationId, message);
            if (lockedId == null) {
                busyConversations.add(conversation.id());
                lockedId = conversation.id();
            }
            SseEmitter emitter = new SseEmitter(timeout.toMillis());
            var stream = new EventStream(emitter);
            stream.send("conversation", conversation);
            UUID id = conversation.id();
            executor.execute(() -> answer(id, history, message, externalContentRead, stream));
            return emitter;
        } catch (RuntimeException e) {
            if (lockedId != null) {
                busyConversations.remove(lockedId);
            }
            throw e;
        }
    }

    private void answer(UUID conversationId, List<HistoryEntry> history, String message, boolean externalContentRead,
                        EventStream stream) {
        try {
            Assistant.Reply reply = assistant.respond(
                    new Assistant.Request(conversationId, history, message, externalContentRead), stream);
            MessageView saved = conversations.recordAssistantMessage(conversationId, reply.text(), reply.agent(),
                    reply.externalContentRead());
            stream.send("message", saved);
        } catch (UserFacingException e) {
            log.info("Réponse impossible : {}", e.getMessage());
            keepExternalContentMark(conversationId, stream);
            stream.send("error", Map.of("message", e.getMessage()));
        } catch (RuntimeException e) {
            log.error("Erreur pendant la réponse dans la conversation {}", conversationId, e);
            keepExternalContentMark(conversationId, stream);
            stream.send("error", Map.of("message", "Une erreur inattendue est survenue. Réessaie dans un instant."));
        } finally {
            busyConversations.remove(conversationId);
            stream.send("done", Map.of());
            stream.complete();
        }
    }

    /** Sans réponse enregistrée, la lecture d'un contenu externe est notée quand même sur la conversation. */
    private void keepExternalContentMark(UUID conversationId, EventStream stream) {
        if (!stream.externalContentRead()) {
            return;
        }
        try {
            conversations.markExternalContentRead(conversationId);
        } catch (RuntimeException e) {
            log.warn("Impossible de marquer la conversation {} comme ayant lu un contenu externe", conversationId, e);
        }
    }

    @Override
    public void destroy() {
        executor.shutdown();
    }

    /** Envoi SSE tolérant : si le client est parti, on continue le travail sans rien lui envoyer. */
    private static final class EventStream implements ProgressListener {

        private final SseEmitter emitter;
        private final AtomicBoolean open = new AtomicBoolean(true);
        /** Le délai du flux est le budget de la demande : une fois dépassé, les agents s'arrêtent. */
        private final AtomicBoolean expired = new AtomicBoolean(false);
        private final AtomicBoolean externalContentRead = new AtomicBoolean(false);

        EventStream(SseEmitter emitter) {
            this.emitter = emitter;
            emitter.onCompletion(() -> open.set(false));
            emitter.onTimeout(() -> {
                open.set(false);
                expired.set(true);
            });
            emitter.onError(e -> open.set(false));
        }

        @Override
        public boolean cancelled() {
            return expired.get();
        }

        @Override
        public void onProgress(String agent, String detail) {
            send("progress", Map.of("agent", agent, "detail", detail));
        }

        @Override
        public void onActionProposed(PendingActionView action) {
            send("action", action);
        }

        @Override
        public void onExternalContentRead() {
            externalContentRead.set(true);
        }

        boolean externalContentRead() {
            return externalContentRead.get();
        }

        synchronized void send(String name, Object data) {
            if (!open.get()) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                open.set(false);
            }
        }

        synchronized void complete() {
            if (open.getAndSet(false)) {
                emitter.complete();
            }
        }
    }
}
