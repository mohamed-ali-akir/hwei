-- Mémoire longue : faits durables confiés par l'utilisateur, retrouvés par recherche plein texte (ADR 0004).

CREATE TABLE memory_fact (
    id          UUID PRIMARY KEY,
    content     VARCHAR(500) NOT NULL,
    category    VARCHAR(32)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    search      TSVECTOR GENERATED ALWAYS AS (to_tsvector('french', content)) STORED
);

CREATE INDEX idx_memory_fact_search ON memory_fact USING GIN (search);
CREATE UNIQUE INDEX uq_memory_fact_content ON memory_fact (lower(content));
