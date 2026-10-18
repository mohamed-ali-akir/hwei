package dev.hwei.ai;

import dev.hwei.assistant.ProgressListener;
import java.util.UUID;

/**
 * @param conversationId conversation d'origine, nulle pour une tâche de fond (brief du matin…)
 */
public record ToolContext(UUID conversationId, ProgressListener progress) {

    public static ToolContext background() {
        return new ToolContext(null, ProgressListener.NONE);
    }
}
