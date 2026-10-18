package dev.hwei.action;

import dev.hwei.common.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * Une action à effet de bord proposée par un agent. Cycle de vie :
 * <pre>
 * PENDING ─┬─ approve ─► (SERVER)  EXECUTED | FAILED
 *          │            (DESKTOP) APPROVED ─ report ─► EXECUTED | FAILED
 *          ├─ reject ──► REJECTED
 *          └─ délai ───► EXPIRED
 * </pre>
 */
@Entity
@Table(name = "pending_action")
public class PendingAction {

    public enum Status { PENDING, APPROVED, REJECTED, EXECUTED, FAILED, EXPIRED }

    @Id
    private UUID id;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(nullable = false, length = 48)
    private String kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ActionExecutor executor;

    @Column(nullable = false, length = 500)
    private String summary;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(columnDefinition = "text")
    private String result;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Version
    private long version;

    protected PendingAction() {
        // JPA
    }

    PendingAction(UUID conversationId, String kind, ActionExecutor executor, String summary, String payload,
                  Instant now) {
        this.id = UUID.randomUUID();
        this.conversationId = conversationId;
        this.kind = kind;
        this.executor = executor;
        this.summary = summary.length() > 500 ? summary.substring(0, 499) + "…" : summary;
        this.payload = payload;
        this.status = Status.PENDING;
        this.createdAt = now;
    }

    void approve(Instant now) {
        requireStatus(Status.PENDING);
        this.status = Status.APPROVED;
        this.decidedAt = now;
    }

    void reject(Instant now) {
        requireStatus(Status.PENDING);
        this.status = Status.REJECTED;
        this.decidedAt = now;
    }

    void expire(Instant now) {
        requireStatus(Status.PENDING);
        this.status = Status.EXPIRED;
        this.decidedAt = now;
    }

    void complete(boolean success, String detail) {
        requireStatus(Status.APPROVED);
        this.status = success ? Status.EXECUTED : Status.FAILED;
        this.result = detail;
    }

    private void requireStatus(Status expected) {
        if (status != expected) {
            throw new ConflictException("L'action est déjà dans l'état " + status);
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public String getKind() {
        return kind;
    }

    public ActionExecutor getExecutor() {
        return executor;
    }

    public String getSummary() {
        return summary;
    }

    public String getPayload() {
        return payload;
    }

    public Status getStatus() {
        return status;
    }

    public String getResult() {
        return result;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
