package dev.hwei.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ChatServiceTest {

    private final Instant now = Instant.parse("2026-10-18T08:00:00Z");
    private final ChatService service = new ChatService(Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void repondAuMessageEnEcho() {
        ChatResponse response = service.reply(new ChatRequest("  Qu'est-ce que j'ai demain ?  "));

        assertThat(response.reply()).contains("« Qu'est-ce que j'ai demain ? »");
        assertThat(response.agent()).isEqualTo("echo");
        assertThat(response.timestamp()).isEqualTo(now);
    }
}
