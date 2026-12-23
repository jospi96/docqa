CREATE TABLE app_user (
    id             BIGSERIAL PRIMARY KEY,
    username       TEXT        NOT NULL,
    password_hash  TEXT        NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX app_user_username_idx ON app_user (lower(username));

-- NULL solo per i documenti caricati prima degli account: li prende il primo utente che si registra.
ALTER TABLE document ADD COLUMN owner_id BIGINT REFERENCES app_user (id) ON DELETE CASCADE;
CREATE INDEX document_owner_idx ON document (owner_id);

ALTER TABLE chunk ADD COLUMN learned_at TIMESTAMPTZ;
ALTER TABLE chunk ADD COLUMN learn_attempts INTEGER NOT NULL DEFAULT 0;

-- L'indice HNSW è approssimato e filtra per documento solo dopo la ricerca: con molti PDF può restituire
-- pochi risultati o nessuno. Con qualche migliaio di blocchi la ricerca esatta è comunque veloce.
DROP INDEX chunk_embedding_idx;

CREATE TABLE concept (
    id           BIGSERIAL PRIMARY KEY,
    owner_id     BIGINT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    concept_key  TEXT   NOT NULL,
    name         TEXT   NOT NULL,
    description  TEXT   NOT NULL,
    UNIQUE (owner_id, concept_key)
);

CREATE TABLE concept_mention (
    concept_id  BIGINT NOT NULL REFERENCES concept (id) ON DELETE CASCADE,
    chunk_id    BIGINT NOT NULL REFERENCES chunk (id) ON DELETE CASCADE,
    PRIMARY KEY (concept_id, chunk_id)
);
CREATE INDEX concept_mention_chunk_idx ON concept_mention (chunk_id);

CREATE TABLE concept_relation (
    id         BIGSERIAL PRIMARY KEY,
    source_id  BIGINT NOT NULL REFERENCES concept (id) ON DELETE CASCADE,
    target_id  BIGINT NOT NULL REFERENCES concept (id) ON DELETE CASCADE,
    chunk_id   BIGINT NOT NULL REFERENCES chunk (id) ON DELETE CASCADE,
    label      TEXT   NOT NULL
);
CREATE INDEX concept_relation_source_idx ON concept_relation (source_id);
CREATE INDEX concept_relation_target_idx ON concept_relation (target_id);
CREATE INDEX concept_relation_chunk_idx ON concept_relation (chunk_id);

CREATE TABLE concept_map (
    id           BIGSERIAL PRIMARY KEY,
    owner_id     BIGINT      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    document_id  UUID        REFERENCES document (id) ON DELETE CASCADE,
    title        TEXT        NOT NULL,
    content      TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX concept_map_owner_idx ON concept_map (owner_id);
