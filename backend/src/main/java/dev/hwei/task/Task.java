package dev.hwei.task;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "task")
class Task {

    static final int TITLE_MAX = 300;
    static final int NOTES_MAX = 4000;

    @Id
    private UUID id;

    @Column(nullable = false, length = TITLE_MAX)
    private String title;

    @Column(columnDefinition = "text")
    private String notes;

    @Column(name = "due_at")
    private Instant dueAt;

    @Column(name = "remind_at")
    private Instant remindAt;

    @Column(name = "reminded_at")
    private Instant remindedAt;

    @Column(name = "done_at")
    private Instant doneAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Task() {
        // JPA
    }

    Task(String title, String notes, Instant dueAt, Instant remindAt, Instant now) {
        this.id = UUID.randomUUID();
        this.createdAt = now;
        update(title, notes, dueAt, remindAt, now);
    }

    final void update(String title, String notes, Instant dueAt, Instant remindAt, Instant now) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Le titre est obligatoire");
        }
        if (title.strip().length() > TITLE_MAX) {
            throw new IllegalArgumentException("Le titre dépasse " + TITLE_MAX + " caractères");
        }
        if (notes != null && notes.length() > NOTES_MAX) {
            throw new IllegalArgumentException("Les notes dépassent " + NOTES_MAX + " caractères");
        }
        this.title = title.strip();
        this.notes = notes == null || notes.isBlank() ? null : notes.strip();
        dueAt = micros(dueAt);
        remindAt = micros(remindAt);
        this.dueAt = dueAt;
        if (remindAt == null || !remindAt.equals(this.remindAt)) {
            // Nouveau rappel (ou rappel retiré) : il pourra être envoyé à nouveau.
            this.remindedAt = null;
        }
        this.remindAt = remindAt;
        this.updatedAt = now;
    }

    /** PostgreSQL stocke les dates à la microseconde. */
    private static Instant micros(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }

    void complete(Instant now) {
        if (doneAt == null) {
            doneAt = now;
            updatedAt = now;
        }
    }

    void reopen(Instant now) {
        if (doneAt != null) {
            doneAt = null;
            updatedAt = now;
        }
    }

    void markReminded(Instant now) {
        this.remindedAt = now;
    }

    UUID getId() {
        return id;
    }

    String getTitle() {
        return title;
    }

    String getNotes() {
        return notes;
    }

    Instant getDueAt() {
        return dueAt;
    }

    Instant getRemindAt() {
        return remindAt;
    }

    Instant getDoneAt() {
        return doneAt;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
