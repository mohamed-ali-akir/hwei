package dev.hwei.chat;

import java.time.Instant;

public record ChatResponse(
        String reply,
        String agent,
        Instant timestamp
) {
}
