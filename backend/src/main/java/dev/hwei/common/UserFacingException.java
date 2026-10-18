package dev.hwei.common;

/**
 * Erreur prévue dont le message peut être montré tel quel à l'utilisateur
 * (budget atteint, modèle indisponible…). Les autres erreurs sont masquées derrière un message générique.
 */
public class UserFacingException extends RuntimeException {

    public UserFacingException(String message) {
        super(message);
    }

    public UserFacingException(String message, Throwable cause) {
        super(message, cause);
    }
}
