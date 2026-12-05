package dev.hwei.google;

import java.time.Instant;

/**
 * État et gestion de la connexion au compte Google.
 * OAuth réel en temps normal ({@link GoogleAuthService}) ; un compte fictif, impossible à connecter
 * ou à déconnecter, sous le profil {@code demo}.
 */
public interface GoogleConnection {

    record Status(boolean configured, boolean connected, String email, Instant connectedAt) {
    }

    Status status();

    /** @return l'URL à ouvrir dans le navigateur pour autoriser Hwei */
    String startAuthorization();

    /** Échange le code reçu sur la page de retour contre des jetons, puis enregistre le compte. */
    Status completeAuthorization(String code, String state);

    void disconnect();
}
