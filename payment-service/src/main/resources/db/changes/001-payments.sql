--liquibase formatted sql

--changeset maksflower:001-payments
CREATE TABLE payments (
    id               UUID PRIMARY KEY,
    order_id         UUID        NOT NULL UNIQUE,
    customer_id      UUID        NOT NULL,
    amount_kzt       BIGINT      NOT NULL CHECK (amount_kzt >= 0),
    status           VARCHAR(20) NOT NULL,
    cancel_requested BOOLEAN     NOT NULL DEFAULT false,
    -- Пока срок не вышел, платёж обрабатывает один запрос. NULL при PROCESSING = исход неизвестен
    lease_until      TIMESTAMPTZ,
    bank_reference   VARCHAR(40),
    failure_reason   VARCHAR(100),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX payments_to_void ON payments (updated_at) WHERE status = 'PROCESSING' AND cancel_requested;

--changeset maksflower:001-idempotency
CREATE TABLE idempotency_keys (
    customer_id  UUID         NOT NULL,
    key          VARCHAR(100) NOT NULL,
    request_hash VARCHAR(64)  NOT NULL,
    lease_until  TIMESTAMPTZ  NOT NULL,
    response     TEXT, -- заполнен, когда запрос завершён
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (customer_id, key)
);

--changeset maksflower:001-bank-simulator
-- Журнал «чужого» банка. Сервис читает его только через HTTP и для показа числа списаний
CREATE TABLE bank_ledger (
    charge_key UUID PRIMARY KEY,
    amount_kzt BIGINT      NOT NULL,
    outcome    VARCHAR(20) NOT NULL,
    reference  VARCHAR(40) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
