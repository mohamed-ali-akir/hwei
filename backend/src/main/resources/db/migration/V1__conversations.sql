-- Conversations et messages échangés avec Hwei.

CREATE TABLE conversation (
    id          UUID PRIMARY KEY,
    title       VARCHAR(200) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_conversation_updated_at ON conversation (updated_at DESC);

CREATE TABLE message (
    id               UUID PRIMARY KEY,
    conversation_id  UUID        NOT NULL REFERENCES conversation (id) ON DELETE CASCADE,
    role             VARCHAR(16) NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content          TEXT        NOT NULL,
    agent            VARCHAR(32),
    created_at       TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_message_conversation_created ON message (conversation_id, created_at);

-- Chaque appel au modèle, pour suivre les coûts et appliquer le budget mensuel.
CREATE TABLE llm_usage (
    id                  BIGSERIAL PRIMARY KEY,
    conversation_id     UUID REFERENCES conversation (id) ON DELETE SET NULL,
    agent               VARCHAR(32)  NOT NULL,
    model               VARCHAR(64)  NOT NULL,
    input_tokens        BIGINT       NOT NULL,
    output_tokens       BIGINT       NOT NULL,
    cache_read_tokens   BIGINT       NOT NULL,
    cache_write_tokens  BIGINT       NOT NULL,
    cost_usd            NUMERIC(12, 6) NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_llm_usage_created_at ON llm_usage (created_at);
