package dev.hwei.demo;

import dev.hwei.common.ConflictException;
import dev.hwei.google.GoogleConnection;
import java.time.Clock;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Compte Google fictif du mode démo : toujours « connecté » à l'agenda et à la boîte fictifs.
 * Connecter un vrai compte ou déconnecter le faux est refusé : la démo ne peut jamais atteindre Google.
 */
@Component
@Profile("demo")
class DemoGoogleConnection implements GoogleConnection {

    static final String REFUSED = "Mode démo : agenda et mails sont fictifs, la connexion à un vrai compte Google est désactivée.";

    private final Instant connectedAt;

    DemoGoogleConnection(Clock clock) {
        this.connectedAt = clock.instant();
    }

    @Override
    public Status status() {
        return new Status(true, true, DemoMailbox.OWNER, connectedAt);
    }

    @Override
    public String startAuthorization() {
        throw new ConflictException(REFUSED);
    }

    @Override
    public Status completeAuthorization(String code, String state) {
        // Le contrôleur affiche ce message sur la page de retour.
        throw new IllegalArgumentException(REFUSED);
    }

    @Override
    public void disconnect() {
        throw new ConflictException(REFUSED);
    }
}
