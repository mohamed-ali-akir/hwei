package dev.hwei.conversation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "conversation")
public class Conversation {

    static final int TITLE_MAX_LENGTH = 200;

    @Id
    private UUID id;

    @Column(nullable = false, length = TITLE_MAX_LENGTH)
    private String title;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Une réponse a été rédigée après la lecture d'un contenu externe : elle peut recopier une consigne
     * piégée, qui revient au modèle dans l'historique. Le marqueur ne retombe jamais pour cette conversation.
     */
    @Column(name = "external_content_read", nullable = false)
    private boolean externalContentRead;

    protected Conversation() {
        // JPA
    }

    public Conversation(String title, Instant now) {
        this.id = UUID.randomUUID();
        this.title = titleFrom(title);
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Titre lisible tiré du premier message : une ligne, tronquée proprement. */
    static String titleFrom(String text) {
        String singleLine = Objects.requireNonNullElse(text, "").strip().replaceAll("\\s+", " ");
        if (singleLine.isEmpty()) {
            return "Nouvelle conversation";
        }
        if (singleLine.length() <= 60) {
            return singleLine;
        }
        return singleLine.substring(0, 59).strip() + "…";
    }

    void touch(Instant now) {
        this.updatedAt = now;
    }

    void markExternalContentRead() {
        this.externalContentRead = true;
    }

    public boolean isExternalContentRead() {
        return externalContentRead;
    }

    public UUID getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
