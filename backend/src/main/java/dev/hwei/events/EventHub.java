package dev.hwei.events;

import dev.hwei.common.ServiceUnavailableException;
import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Diffuse les {@link HweiEvent} à toutes les applis connectées via Server-Sent Events.
 * Un client déconnecté est simplement retiré : il rattrapera l'état en rechargeant à sa reconnexion.
 */
@Component
public class EventHub {

    private static final Logger log = LoggerFactory.getLogger(EventHub.class);
    static final Duration EMITTER_TIMEOUT = Duration.ofMinutes(30);
    static final int MAX_SUBSCRIBERS = 16;

    private final Set<SseEmitter> emitters = ConcurrentHashMap.newKeySet();

    public SseEmitter subscribe() {
        if (emitters.size() >= MAX_SUBSCRIBERS) {
            throw new ServiceUnavailableException("Trop de connexions temps réel ouvertes");
        }
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT.toMillis());
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        emitters.add(emitter);
        send(emitter, SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON));
        return emitter;
    }

    @EventListener
    public void on(HweiEvent event) {
        broadcast(event);
    }

    /** @return le nombre d'applis qui ont bien reçu l'événement */
    public int broadcast(HweiEvent event) {
        int delivered = 0;
        for (SseEmitter emitter : emitters) {
            if (send(emitter, SseEmitter.event().name(event.type()).data(event.data(), MediaType.APPLICATION_JSON))) {
                delivered++;
            }
        }
        return delivered;
    }

    /** Commentaire SSE régulier pour que les proxys et le client ne coupent pas une connexion silencieuse. */
    @Scheduled(fixedDelayString = "PT25S")
    public void heartbeat() {
        for (SseEmitter emitter : emitters) {
            send(emitter, SseEmitter.event().comment("ping"));
        }
    }

    public int subscriberCount() {
        return emitters.size();
    }

    private boolean send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            synchronized (emitter) {
                emitter.send(event);
            }
            return true;
        } catch (IOException | IllegalStateException e) {
            log.debug("Client SSE déconnecté : {}", e.getMessage());
            emitters.remove(emitter);
            emitter.completeWithError(e);
            return false;
        }
    }
}
