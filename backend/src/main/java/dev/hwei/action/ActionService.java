package dev.hwei.action;

import dev.hwei.common.NotFoundException;
import dev.hwei.events.HweiEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cycle de vie des actions proposées par les agents (ADR 0003).
 *
 * <p>L'exécution d'une action serveur se fait <b>hors transaction</b> : on ne garde pas une connexion
 * à la base ouverte pendant un appel à Google. Si le serveur s'arrête entre la confirmation et la fin
 * de l'exécution, la tâche de nettoyage marque l'action comme échouée plutôt que de la relancer
 * (on préfère ne pas envoyer deux fois le même mail).
 */
@Service
public class ActionService {

    private static final Logger log = LoggerFactory.getLogger(ActionService.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    static final Duration PENDING_TTL = Duration.ofHours(24);
    static final Duration SERVER_EXECUTION_TIMEOUT = Duration.ofMinutes(10);
    static final Duration DESKTOP_EXECUTION_TIMEOUT = Duration.ofHours(1);

    private final PendingActionRepository repository;
    private final Map<String, ActionHandler> handlers;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    ActionService(PendingActionRepository repository, ObjectProvider<ActionHandler> handlers, TransactionTemplate tx,
                  JsonMapper json, Clock clock, ApplicationEventPublisher events) {
        this.repository = repository;
        this.handlers = handlers.orderedStream().collect(Collectors.toUnmodifiableMap(ActionHandler::kind, Function.identity()));
        this.tx = tx;
        this.json = json;
        this.clock = clock;
        this.events = events;
    }

    /** Résultat d'une action, publié pour que la conversation et l'appli PC en soient informées. */
    public record ActionChanged(PendingActionView action) {
    }

    public PendingActionView propose(UUID conversationId, String kind, String summary, Map<String, Object> payload) {
        ActionHandler handler = handlers.get(kind);
        if (handler == null) {
            throw new IllegalArgumentException("Type d'action inconnu : " + kind);
        }
        String serialized = json.writeValueAsString(payload);
        PendingActionView view = tx.execute(status -> toView(repository.save(new PendingAction(
                conversationId, kind, handler.executor(), summary, serialized, clock.instant()))));
        publish(view);
        return view;
    }

    public PendingActionView approve(UUID id) {
        PendingActionView approved = tx.execute(status -> {
            PendingAction action = require(id);
            action.approve(clock.instant());
            return toView(action);
        });
        if (approved.executor() == ActionExecutor.DESKTOP) {
            // L'appli PC récupère l'action, l'exécute puis rapporte le résultat.
            publish(approved);
            return approved;
        }
        return runOnServer(approved);
    }

    public PendingActionView reject(UUID id) {
        PendingActionView view = tx.execute(status -> {
            PendingAction action = require(id);
            action.reject(clock.instant());
            return toView(action);
        });
        publish(view);
        return view;
    }

    /** Compte rendu de l'appli PC après exécution d'une action {@link ActionExecutor#DESKTOP}. */
    public PendingActionView reportDesktopResult(UUID id, boolean success, String detail) {
        PendingActionView view = tx.execute(status -> {
            PendingAction action = require(id);
            if (action.getExecutor() != ActionExecutor.DESKTOP) {
                throw new IllegalArgumentException("Cette action est exécutée par le serveur");
            }
            action.complete(success, truncate(detail));
            return toView(action);
        });
        publish(view);
        return view;
    }

    public List<PendingActionView> listOpen() {
        return tx.execute(status -> repository
                .findByStatusInOrderByCreatedAtDesc(EnumSet.of(PendingAction.Status.PENDING, PendingAction.Status.APPROVED))
                .stream().map(this::toView).toList());
    }

    public List<PendingActionView> approvedForDesktop() {
        return tx.execute(status -> repository
                .findByExecutorAndStatusOrderByCreatedAtAsc(ActionExecutor.DESKTOP, PendingAction.Status.APPROVED)
                .stream().map(this::toView).toList());
    }

    public PendingActionView get(UUID id) {
        return tx.execute(status -> toView(require(id)));
    }

    private PendingActionView runOnServer(PendingActionView approved) {
        boolean success;
        String detail;
        try {
            detail = handlers.get(approved.kind()).execute(approved.payload());
            success = true;
        } catch (Exception e) {
            log.warn("Échec de l'action {} ({})", approved.id(), approved.kind(), e);
            detail = "Échec : " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            success = false;
        }
        boolean finalSuccess = success;
        String finalDetail = truncate(detail);
        PendingActionView done = tx.execute(status -> {
            PendingAction action = require(approved.id());
            action.complete(finalSuccess, finalDetail);
            return toView(action);
        });
        publish(done);
        return done;
    }

    /** Expire les propositions oubliées et clôt les exécutions interrompues. */
    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    public void cleanUp() {
        Instant now = clock.instant();
        List<PendingActionView> changed = tx.execute(status -> {
            var updated = new java.util.ArrayList<PendingActionView>();
            for (PendingAction action : repository.findByStatusAndCreatedAtBefore(
                    PendingAction.Status.PENDING, now.minus(PENDING_TTL))) {
                action.expire(now);
                updated.add(toView(action));
            }
            for (PendingAction action : repository.findByStatusAndCreatedAtBefore(
                    PendingAction.Status.APPROVED, now.minus(SERVER_EXECUTION_TIMEOUT))) {
                Duration timeout = action.getExecutor() == ActionExecutor.SERVER
                        ? SERVER_EXECUTION_TIMEOUT : DESKTOP_EXECUTION_TIMEOUT;
                if (action.getDecidedAt() != null && action.getDecidedAt().isBefore(now.minus(timeout))) {
                    action.complete(false, "Interrompue : aucune confirmation d'exécution reçue");
                    updated.add(toView(action));
                }
            }
            return updated;
        });
        changed.forEach(this::publish);
    }

    private PendingAction require(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Action " + id + " introuvable"));
    }

    private PendingActionView toView(PendingAction a) {
        return new PendingActionView(a.getId(), a.getConversationId(), a.getKind(), a.getExecutor(), a.getSummary(),
                new HashMap<>(json.readValue(a.getPayload(), MAP)), a.getStatus(), a.getResult(), a.getCreatedAt(),
                a.getDecidedAt());
    }

    private void publish(PendingActionView view) {
        events.publishEvent(new ActionChanged(view));
        events.publishEvent(new HweiEvent("action", view));
    }

    private static String truncate(String detail) {
        if (detail == null) {
            return null;
        }
        return detail.length() > 4000 ? detail.substring(0, 3999) + "…" : detail;
    }
}
