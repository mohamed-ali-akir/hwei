package dev.hwei.common;

/** Une dépendance externe (Google, modèle IA…) n'est pas configurée ou ne répond pas. */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
