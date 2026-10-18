package dev.hwei.ai;

/** Un tour de dialogue passé, en texte. */
public record Turn(Role role, String text) {

    public enum Role { USER, ASSISTANT }
}
