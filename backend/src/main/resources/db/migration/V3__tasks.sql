-- Tâches et rappels.

CREATE TABLE task (
    id           UUID PRIMARY KEY,
    title        VARCHAR(300) NOT NULL,
    notes        TEXT,
    due_at       TIMESTAMPTZ,
    remind_at    TIMESTAMPTZ,
    reminded_at  TIMESTAMPTZ,
    done_at      TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL,
    version      BIGINT       NOT NULL DEFAULT 0
);

-- Le planificateur cherche les rappels à envoyer toutes les 30 secondes.
CREATE INDEX idx_task_pending_reminder ON task (remind_at)
    WHERE reminded_at IS NULL AND done_at IS NULL AND remind_at IS NOT NULL;

CREATE INDEX idx_task_open_due ON task (due_at) WHERE done_at IS NULL;
