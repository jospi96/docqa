CREATE TABLE quiz_question (
    id               BIGSERIAL PRIMARY KEY,
    chunk_id         BIGINT      NOT NULL REFERENCES chunk (id) ON DELETE CASCADE,
    question         TEXT        NOT NULL,
    expected_answer  TEXT        NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX quiz_question_chunk_idx ON quiz_question (chunk_id);
