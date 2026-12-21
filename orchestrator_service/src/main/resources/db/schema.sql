CREATE TABLE IF NOT EXISTS saga_instances (
    saga_id         VARCHAR(64)    PRIMARY KEY,
    idempotency_key VARCHAR(128)   NOT NULL UNIQUE,
    from_account_id VARCHAR(64)    NOT NULL,
    to_account_id   VARCHAR(64)    NOT NULL,
    amount          NUMERIC(19, 4) NOT NULL,
    status          VARCHAR(24)    NOT NULL,
    steps_log       TEXT           NOT NULL,
    error_message   VARCHAR(500),
    created_at      TIMESTAMPTZ    NOT NULL,
    updated_at      TIMESTAMPTZ    NOT NULL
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

CREATE INDEX IF NOT EXISTS idx_saga_outbox_unpublished ON outbox_events (published, created_at);
