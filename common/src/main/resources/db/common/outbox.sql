--liquibase formatted sql

--changeset maksflower:common-outbox
CREATE TABLE outbox (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic       VARCHAR(100) NOT NULL,
    message_key VARCHAR(64)  NOT NULL,
    type        VARCHAR(64)  NOT NULL,
    payload     TEXT         NOT NULL,
    traceparent VARCHAR(64),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- Таблица-очередь: строки быстро появляются и исчезают, чистим её чаще обычного
ALTER TABLE outbox SET (autovacuum_vacuum_scale_factor = 0.0, autovacuum_vacuum_threshold = 5000);
