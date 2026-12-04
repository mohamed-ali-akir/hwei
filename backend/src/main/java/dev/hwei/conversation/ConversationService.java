package dev.hwei.conversation;

import dev.hwei.common.NotFoundException;
import dev.hwei.config.HweiProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConversationService {

    private static final int MAX_PAGE_SIZE = 100;

    private final ConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final Clock clock;
    private final int historySize;

    ConversationService(ConversationRepository conversations, ChatMessageRepository messages, Clock clock,
                        HweiProperties properties) {
        this.conversations = conversations;
        this.messages = messages;
        this.clock = clock;
        this.historySize = properties.conversation().historySize();
    }

    public record ConversationView(UUID id, String title, Instant createdAt, Instant updatedAt) {

        static ConversationView of(Conversation c) {
            return new ConversationView(c.getId(), c.getTitle(), c.getCreatedAt(), c.getUpdatedAt());
        }
    }

    public record MessageView(UUID id, ChatMessage.Role role, String content, String agent, Instant createdAt) {

        static MessageView of(ChatMessage m) {
            return new MessageView(m.getId(), m.getRole(), m.getContent(), m.getAgent(), m.getCreatedAt());
        }
    }

    /** Un tour de dialogue tel qu'il est renvoyé au modèle comme contexte. */
    public record HistoryEntry(ChatMessage.Role role, String content) {
    }

    /** Démarre une conversation si {@code conversationId} est nul, puis enregistre le message de l'utilisateur. */
    @Transactional
    public ConversationView recordUserMessage(UUID conversationId, String content) {
        Instant now = clock.instant();
        Conversation conversation = conversationId == null
                ? conversations.save(new Conversation(content, now))
                : require(conversationId);
        conversation.touch(now);
        messages.save(new ChatMessage(conversation.getId(), ChatMessage.Role.USER, content, null, now));
        return ConversationView.of(conversation);
    }

    @Transactional
    public MessageView recordAssistantMessage(UUID conversationId, String content, String agent) {
        return recordAssistantMessage(conversationId, content, agent, false);
    }

    /**
     * @param externalContentRead vrai si la réponse a été rédigée après la lecture d'un contenu externe : la
     *                            conversation reste alors marquée pour tous les messages suivants
     */
    @Transactional
    public MessageView recordAssistantMessage(UUID conversationId, String content, String agent,
                                              boolean externalContentRead) {
        Instant now = clock.instant();
        Conversation conversation = require(conversationId);
        conversation.touch(now);
        if (externalContentRead) {
            conversation.markExternalContentRead();
        }
        ChatMessage saved = messages.save(
                new ChatMessage(conversationId, ChatMessage.Role.ASSISTANT, content, agent, now));
        return MessageView.of(saved);
    }

    /**
     * Marque la conversation quand un contenu externe a été lu mais que la réponse n'a pas été enregistrée
     * (erreur, délai dépassé) : les cartes proposées pendant ce message, et leur résultat noté dans la
     * conversation, peuvent recopier une consigne piégée.
     */
    @Transactional
    public void markExternalContentRead(UUID conversationId) {
        require(conversationId).markExternalContentRead();
    }

    /** Vrai si une réponse de cette conversation a été rédigée après la lecture d'un mail ou d'un agenda. */
    @Transactional(readOnly = true)
    public boolean externalContentRead(UUID conversationId) {
        return require(conversationId).isExternalContentRead();
    }

    /** Les derniers échanges, dans l'ordre chronologique, pour donner du contexte au modèle. */
    @Transactional(readOnly = true)
    public List<HistoryEntry> recentHistory(UUID conversationId) {
        List<ChatMessage> latest = new ArrayList<>(messages.findByConversationIdOrderByCreatedAtDesc(
                conversationId, PageRequest.of(0, historySize)));
        Collections.reverse(latest);
        return latest.stream().map(m -> new HistoryEntry(m.getRole(), m.getContent())).toList();
    }

    @Transactional(readOnly = true)
    public List<ConversationView> list(int limit) {
        return conversations.findAllByOrderByUpdatedAtDesc(PageRequest.of(0, clamp(limit)))
                .stream().map(ConversationView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<MessageView> messages(UUID conversationId, int limit) {
        require(conversationId);
        // Les plus récents d'abord pour que la limite coupe le début de la conversation, pas la fin.
        List<ChatMessage> latest = new ArrayList<>(messages.findByConversationIdOrderByCreatedAtDesc(
                conversationId, PageRequest.of(0, clampMessages(limit))));
        Collections.reverse(latest);
        return latest.stream().map(MessageView::of).toList();
    }

    @Transactional
    public void delete(UUID conversationId) {
        conversations.delete(require(conversationId));
    }

    @Transactional(readOnly = true)
    public boolean exists(UUID conversationId) {
        return conversations.existsById(conversationId);
    }

    private Conversation require(UUID id) {
        return conversations.findById(id)
                .orElseThrow(() -> new NotFoundException("Conversation " + id + " introuvable"));
    }

    private static int clamp(int limit) {
        return Math.clamp(limit, 1, MAX_PAGE_SIZE);
    }

    private static int clampMessages(int limit) {
        return Math.clamp(limit, 1, 1000);
    }
}
