package dev.hwei.action;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record PendingActionView(
        UUID id,
        UUID conversationId,
        String kind,
        ActionExecutor executor,
        String summary,
        Map<String, Object> payload,
        PendingAction.Status status,
        String result,
        Instant createdAt,
        Instant decidedAt
) {
}
