CREATE TABLE IF NOT EXISTS accounts (
    account_id           VARCHAR(64)    PRIMARY KEY,
    username             VARCHAR(100)   NOT NULL UNIQUE,
    first_name           VARCHAR(100)   NOT NULL,
    last_name            VARCHAR(100)   NOT NULL,
    contact_no           VARCHAR(30)    NOT NULL,
    alternate_contact_no VARCHAR(30),
    email                VARCHAR(255)   NOT NULL UNIQUE,
    balance              NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    status               VARCHAR(16)    NOT NULL DEFAULT 'ACTIVE',
    version              BIGINT         NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS balance_operations (
    reference_id   VARCHAR(128)   PRIMARY KEY,
    account_id     VARCHAR(64)    NOT NULL,
    operation_type VARCHAR(16)    NOT NULL,
    amount         NUMERIC(19, 4) NOT NULL,
    created_at     TIMESTAMPTZ    NOT NULL
);

CREATE TABLE IF NOT EXISTS outbox_events (
    event_id     VARCHAR(64)  PRIMARY KEY,
    topic        VARCHAR(64)  NOT NULL,
    event_key    VARCHAR(128) NOT NULL,
    event_type   VARCHAR(64)  NOT NULL,
    payload_json TEXT         NOT NULL,
    published    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_outbox_unpublished ON outbox_events (published, created_at);
