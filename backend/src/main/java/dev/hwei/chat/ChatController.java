package dev.hwei.chat;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Point d'entrée des messages de l'utilisateur. La réponse est un flux SSE :
 * {@code conversation} → {@code progress}* / {@code action}* → {@code message} | {@code error} → {@code done}.
 */
@RestController
@RequestMapping("/api/v1/chat")
class ChatController {

    static final int MAX_MESSAGE_LENGTH = 8000;

    private final ChatService chatService;

    ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    /** @param conversationId nul pour démarrer une nouvelle conversation */
    record ChatRequest(UUID conversationId, @NotBlank @Size(max = MAX_MESSAGE_LENGTH) String message) {
    }

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter send(@Valid @RequestBody ChatRequest request) {
        return chatService.send(request.conversationId(), request.message().strip());
    }
}
