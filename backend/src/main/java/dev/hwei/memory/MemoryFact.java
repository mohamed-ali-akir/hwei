package dev.hwei.memory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "memory_fact")
class MemoryFact {

    static final int CONTENT_MAX = 500;

    @Id
    private UUID id;

    @Column(nullable = false, length = CONTENT_MAX)
    private String content;

    @Column(nullable = false, length = 32)
    private String category;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MemoryFact() {
        // JPA
    }

    MemoryFact(String content, MemoryCategory category, Instant now) {
        this.id = UUID.randomUUID();
        this.createdAt = now;
        update(content, category, now);
    }

    final void update(String content, MemoryCategory category, Instant now) {
        String clean = content == null ? "" : content.strip().replaceAll("\\s+", " ");
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Un souvenir ne peut pas être vide");
        }
        if (clean.length() > CONTENT_MAX) {
            throw new IllegalArgumentException("Un souvenir fait au plus " + CONTENT_MAX + " caractères");
        }
        this.content = clean;
        this.category = category.name();
        this.updatedAt = now;
    }

    UUID getId() {
        return id;
    }

    String getContent() {
        return content;
    }

    MemoryCategory getCategory() {
        return MemoryCategory.valueOf(category);
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
