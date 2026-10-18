package dev.hwei.common;

/** L'opération n'est pas possible dans l'état actuel de la ressource (ex. : action déjà confirmée). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
