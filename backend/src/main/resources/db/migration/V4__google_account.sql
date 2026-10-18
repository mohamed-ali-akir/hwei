-- Compte Google connecté (un seul : Hwei n'a qu'un utilisateur). Le jeton est chiffré (AES-256-GCM).

CREATE TABLE google_account (
    id             SMALLINT PRIMARY KEY CHECK (id = 1),
    email          VARCHAR(320),
    refresh_token  TEXT        NOT NULL,
    scopes         TEXT        NOT NULL,
    connected_at   TIMESTAMPTZ NOT NULL
);
