--liquibase formatted sql

--changeset maksflower:001-bouquets
CREATE TABLE bouquets (
    id          UUID PRIMARY KEY,
    slug        VARCHAR(60)  NOT NULL UNIQUE,
    name        VARCHAR(120) NOT NULL,
    description VARCHAR(500) NOT NULL,
    category    VARCHAR(20)  NOT NULL,
    price_kzt   BIGINT       NOT NULL CHECK (price_kzt > 0),
    version     BIGINT       NOT NULL DEFAULT 0
);

--changeset maksflower:001-stock
CREATE TABLE stock (
    bouquet_id UUID PRIMARY KEY REFERENCES bouquets (id),
    available  INT NOT NULL CHECK (available >= 0),
    reserved   INT NOT NULL DEFAULT 0 CHECK (reserved >= 0),
    sold       INT NOT NULL DEFAULT 0 CHECK (sold >= 0),
    supplied   INT NOT NULL,
    -- Ни один букет не может появиться из воздуха или пропасть
    CONSTRAINT stock_balance CHECK (available + reserved + sold = supplied)
) WITH (fillfactor = 50); -- место для HOT-обновлений горячей строки

--changeset maksflower:001-reservations
CREATE TABLE reservations (
    order_id   UUID PRIMARY KEY,
    bouquet_id UUID        NOT NULL,
    quantity   INT         NOT NULL CHECK (quantity > 0),
    status     VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
