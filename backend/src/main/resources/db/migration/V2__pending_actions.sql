-- Actions proposées par les agents, exécutées uniquement après confirmation (ADR 0003).

CREATE TABLE pending_action (
    id               UUID PRIMARY KEY,
    conversation_id  UUID REFERENCES conversation (id) ON DELETE SET NULL,
    kind             VARCHAR(48)  NOT NULL,
    executor         VARCHAR(16)  NOT NULL CHECK (executor IN ('SERVER', 'DESKTOP')),
    summary          VARCHAR(500) NOT NULL,
    payload          TEXT         NOT NULL,
    status           VARCHAR(16)  NOT NULL
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'EXECUTED', 'FAILED', 'EXPIRED')),
    result           TEXT,
    created_at       TIMESTAMPTZ  NOT NULL,
    decided_at       TIMESTAMPTZ,
    version          BIGINT       NOT NULL DEFAULT 0
);

CREATE INDEX idx_pending_action_status_created ON pending_action (status, created_at);
