package dev.hwei.conversation;

import dev.hwei.conversation.ConversationService.ConversationView;
import dev.hwei.conversation.ConversationService.MessageView;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/conversations")
class ConversationController {

    private final ConversationService service;

    ConversationController(ConversationService service) {
        this.service = service;
    }

    @GetMapping
    List<ConversationView> list(@RequestParam(defaultValue = "30") int limit) {
        return service.list(limit);
    }

    @GetMapping("/{id}/messages")
    List<MessageView> messages(@PathVariable UUID id, @RequestParam(defaultValue = "200") int limit) {
        return service.messages(id, limit);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
