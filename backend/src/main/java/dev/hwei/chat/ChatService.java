package dev.hwei.chat;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class ChatService {

    private final Clock clock;

    public ChatService(Clock clock) {
        this.clock = clock;
    }

    public ChatResponse reply(ChatRequest request) {
        // Remplacé au sprint 3 par l'agent chef (voir docs/plan-v1.md).
        String reply = "Hwei a bien reçu : « " + request.message().strip() + " ». Les agents IA arrivent au sprint 3.";
        return new ChatResponse(reply, "echo", Instant.now(clock));
    }
}
