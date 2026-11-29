-- Index des listes qui n'en avaient pas : tâches terminées, souvenirs récents, actions à exécuter par le PC.

-- TaskRepository.findDone : tâches terminées, les plus récentes d'abord.
CREATE INDEX idx_task_done ON task (done_at DESC) WHERE done_at IS NOT NULL;

-- MemoryRepository.findAllByOrderByUpdatedAtDesc : liste des souvenirs dans les réglages.
CREATE INDEX idx_memory_fact_updated_at ON memory_fact (updated_at DESC);

-- PendingActionRepository.findByExecutorAndStatusOrderByCreatedAtAsc : rattrapage de l'appli PC.
CREATE INDEX idx_pending_action_executor_status ON pending_action (executor, status, created_at);
