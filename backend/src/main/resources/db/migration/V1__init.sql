CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE document (
    id          UUID PRIMARY KEY,
    filename    TEXT        NOT NULL,
    pages       INTEGER     NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE chunk (
    id           BIGSERIAL PRIMARY KEY,
    document_id  UUID    NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    page         INTEGER NOT NULL,
    position     INTEGER NOT NULL,
    content      TEXT    NOT NULL,
    embedding    vector(1024)
);

CREATE INDEX chunk_document_idx ON chunk (document_id);
CREATE INDEX chunk_embedding_idx ON chunk USING hnsw (embedding vector_cosine_ops);
