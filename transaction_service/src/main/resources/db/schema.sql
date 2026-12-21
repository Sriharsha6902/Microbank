CREATE TABLE IF NOT EXISTS transactions (
    transaction_id     VARCHAR(64)    PRIMARY KEY,
    transaction_type   VARCHAR(32)    NOT NULL,
    transaction_code   VARCHAR(64)    NOT NULL UNIQUE,
    ref_transaction_id VARCHAR(64),
    idempotency_key    VARCHAR(128)   UNIQUE,
    from_account_id    VARCHAR(64),
    to_account_id      VARCHAR(64),
    created_at         TIMESTAMPTZ    NOT NULL,
    processed_at       TIMESTAMPTZ,
    status             VARCHAR(32)    NOT NULL,
    amount             NUMERIC(19, 4) NOT NULL,
    description        VARCHAR(500),
    failure_reason     VARCHAR(500)
);
