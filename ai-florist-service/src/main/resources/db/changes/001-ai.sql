--liquibase formatted sql

--changeset akseleu:001-vector-store
CREATE EXTENSION IF NOT EXISTS vector;
-- Структура таблицы задана Spring AI PgVectorStore
CREATE TABLE vector_store (
    id        UUID PRIMARY KEY,
    content   TEXT         NOT NULL,
    metadata  JSONB        NOT NULL,
    embedding VECTOR(1024) NOT NULL
);
CREATE INDEX vector_store_embedding_idx ON vector_store USING hnsw (embedding vector_cosine_ops);

--changeset akseleu:001-chat
-- Имена таблицы и колонок задаёт JdbcChatMemoryRepository; ключ «покупатель:сессия» длиннее стандартных 36
CREATE TABLE spring_ai_chat_memory (
    conversation_id VARCHAR(80) NOT NULL,
    content         TEXT        NOT NULL,
    type            VARCHAR(10) NOT NULL CHECK (type IN ('USER', 'ASSISTANT', 'SYSTEM', 'TOOL')),
    "timestamp"     TIMESTAMP   NOT NULL
);
CREATE INDEX spring_ai_chat_memory_idx ON spring_ai_chat_memory (conversation_id, "timestamp");

CREATE TABLE chat_sessions (
    conversation_id VARCHAR(80) PRIMARY KEY,
    turn            INT         NOT NULL,
    state           JSONB       NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

--changeset akseleu:001-usage
CREATE TABLE ai_usage_logs (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id         UUID           NOT NULL,
    session_id         VARCHAR(80)    NOT NULL,
    model              VARCHAR(100)   NOT NULL,
    prompt_tokens      INT            NOT NULL,
    completion_tokens  INT            NOT NULL,
    total_tokens       INT            NOT NULL,
    estimated_cost_usd NUMERIC(14, 8) NOT NULL,
    latency_ms         BIGINT         NOT NULL,
    tools_called       JSONB          NOT NULL,
    rag_chunks_used    INT            NOT NULL,
    status             VARCHAR(10)    NOT NULL,
    error_message      VARCHAR(500),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX ai_usage_logs_created_idx ON ai_usage_logs (created_at DESC);
CREATE INDEX ai_usage_logs_request_idx ON ai_usage_logs (request_id);
