package dev.hwei.action;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PendingActionRepository extends JpaRepository<PendingAction, UUID> {

    List<PendingAction> findByStatusInOrderByCreatedAtDesc(Collection<PendingAction.Status> statuses);

    List<PendingAction> findByStatusAndCreatedAtBefore(PendingAction.Status status, Instant before);

    List<PendingAction> findByExecutorAndStatusOrderByCreatedAtAsc(ActionExecutor executor, PendingAction.Status status);
}
