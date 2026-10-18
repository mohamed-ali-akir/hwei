package dev.hwei.google;

/** Erreur d'une API Google, avec un message lisible. */
public class GoogleApiException extends RuntimeException {

    private final int status;

    public GoogleApiException(String message, int status) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
