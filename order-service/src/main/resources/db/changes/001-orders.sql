--liquibase formatted sql

--changeset maksflower:001-orders
CREATE TABLE orders (
    id                  UUID PRIMARY KEY,
    customer_id         UUID         NOT NULL,
    idempotency_key     VARCHAR(100) NOT NULL,
    request_hash        VARCHAR(64)  NOT NULL,
    bouquet_id          UUID         NOT NULL,
    bouquet_name        VARCHAR(120),
    quantity            INT          NOT NULL CHECK (quantity > 0),
    unit_price_kzt      BIGINT,
    status              VARCHAR(20)  NOT NULL,
    cancel_reason       VARCHAR(30),
    cancel_requested_at TIMESTAMPTZ,
    reserved_until      TIMESTAMPTZ,
    recipient_name      VARCHAR(100) NOT NULL,
    phone               VARCHAR(20)  NOT NULL,
    address             VARCHAR(300) NOT NULL,
    delivery_date       DATE         NOT NULL,
    card_message        VARCHAR(300),
    created_at          TIMESTAMPTZ  NOT NULL,
    version             BIGINT       NOT NULL,
    CONSTRAINT orders_idempotency UNIQUE (customer_id, idempotency_key)
);
CREATE INDEX orders_by_customer ON orders (customer_id, created_at DESC);
-- Только активные брони: индекс остаётся крошечным при миллионах завершённых заказов
CREATE INDEX orders_expiring ON orders (reserved_until) WHERE status = 'RESERVED' AND cancel_requested_at IS NULL;

--changeset maksflower:001-history
CREATE TABLE order_status_history (
    id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id UUID        NOT NULL REFERENCES orders (id),
    status   VARCHAR(20) NOT NULL,
    reason   VARCHAR(30),
    at       TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX history_by_order ON order_status_history (order_id, id);
