package dev.hwei.ai;

/** Erreur d'outil prévue (paramètre invalide, service non connecté…), expliquée au modèle. */
public class ToolException extends RuntimeException {

    public ToolException(String message) {
        super(message);
    }

    public ToolException(String message, Throwable cause) {
        super(message, cause);
    }
}
