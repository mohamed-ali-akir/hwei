package dev.hwei.google;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "google_account")
class GoogleAccount {

    static final short SINGLETON_ID = 1;

    @Id
    private short id;

    @Column(length = 320)
    private String email;

    /** Jeton de rafraîchissement chiffré par {@link dev.hwei.crypto.SecretCipher}. */
    @Column(name = "refresh_token", nullable = false, columnDefinition = "text")
    private String refreshToken;

    @Column(nullable = false, columnDefinition = "text")
    private String scopes;

    @Column(name = "connected_at", nullable = false)
    private Instant connectedAt;

    protected GoogleAccount() {
        // JPA
    }

    GoogleAccount(String email, String encryptedRefreshToken, String scopes, Instant now) {
        this.id = SINGLETON_ID;
        this.email = email;
        this.refreshToken = encryptedRefreshToken;
        this.scopes = scopes;
        this.connectedAt = now;
    }

    String getEmail() {
        return email;
    }

    String getRefreshToken() {
        return refreshToken;
    }

    /** Même jeton, rechiffré (nouveau format ou nouvelle clé). */
    void replaceRefreshToken(String encryptedRefreshToken) {
        this.refreshToken = encryptedRefreshToken;
    }

    String getScopes() {
        return scopes;
    }

    Instant getConnectedAt() {
        return connectedAt;
    }
}
