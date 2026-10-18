package dev.hwei.events;

/**
 * Événement poussé à l'appli PC en temps réel (rappel, action mise à jour, brief…).
 *
 * @param type nom de l'événement SSE, ex. {@code reminder}, {@code action}
 * @param data contenu sérialisé en JSON
 */
public record HweiEvent(String type, Object data) {
}
