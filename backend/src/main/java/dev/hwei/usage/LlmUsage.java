package dev.hwei.usage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "llm_usage")
class LlmUsage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(nullable = false, length = 64)
    private String agent;

    @Column(nullable = false, length = 64)
    private String model;

    @Column(name = "input_tokens", nullable = false)
    private long inputTokens;

    @Column(name = "output_tokens", nullable = false)
    private long outputTokens;

    @Column(name = "cache_read_tokens", nullable = false)
    private long cacheReadTokens;

    @Column(name = "cache_write_tokens", nullable = false)
    private long cacheWriteTokens;

    @Column(name = "cost_usd", nullable = false, precision = 12, scale = 6)
    private BigDecimal costUsd;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected LlmUsage() {
        // JPA
    }

    LlmUsage(UUID conversationId, String agent, String model, TokenCounts tokens, BigDecimal costUsd, Instant now) {
        this.conversationId = conversationId;
        this.agent = agent;
        this.model = model;
        this.inputTokens = tokens.input();
        this.outputTokens = tokens.output();
        this.cacheReadTokens = tokens.cacheRead();
        this.cacheWriteTokens = tokens.cacheWrite();
        this.costUsd = costUsd;
        this.createdAt = now;
    }
}
