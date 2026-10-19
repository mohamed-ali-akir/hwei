package dev.hwei.intent;

import dev.hwei.assistant.Assistant;
import dev.hwei.assistant.ProgressListener;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Essaie d'abord les intentions rapides (règles), puis confie le reste à l'assistant IA.
 * Fonctionne aussi sans IA configurée : les commandes du quotidien restent utilisables.
 */
public class RoutingAssistant implements Assistant {

    public static final String AGENT = "rapide";
    private static final Logger log = LoggerFactory.getLogger(RoutingAssistant.class);
    static final int MAX_LENGTH = 300;

    private final List<QuickIntent> intents;
    private final Assistant fallback;

    public RoutingAssistant(List<QuickIntent> intents, Assistant fallback) {
        this.intents = List.copyOf(intents);
        this.fallback = fallback;
    }

    @Override
    public Reply respond(Request request, ProgressListener progress) {
        String text = Phrases.clean(request.message());
        // Une demande longue ou composée mérite l'IA : les règles ne couvrent que le simple.
        if (!text.isEmpty() && text.length() <= MAX_LENGTH && !text.contains("\n") && !Phrases.isCompound(text)) {
            for (QuickIntent intent : intents) {
                try {
                    Optional<Reply> reply = intent.handle(text, request, progress);
                    if (reply.isPresent()) {
                        log.debug("Demande traitée sans IA par {}", intent.getClass().getSimpleName());
                        return reply.get();
                    }
                } catch (RuntimeException e) {
                    // Une règle défaillante ne doit jamais bloquer : l'IA prend le relais.
                    log.warn("Intention {} en échec, passage à l'IA", intent.getClass().getSimpleName(), e);
                }
            }
        }
        return fallback.respond(request, progress);
    }
}
