package dev.hwei.chat;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Point d'entrée unique des messages de l'utilisateur.
 * En V1 (sprint 3), il délègue à l'agent chef ; pour l'instant il répond sans IA.
 */
@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    public ChatResponse send(@Valid @RequestBody ChatRequest request) {
        return chatService.reply(request);
    }
}
