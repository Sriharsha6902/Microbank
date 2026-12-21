CREATE TABLE IF NOT EXISTS ledger_entries (
    ledger_entry_id VARCHAR(64)    PRIMARY KEY,
    account_id      VARCHAR(64)    NOT NULL,
    transaction_id  VARCHAR(64)    NOT NULL,
    entry_type      VARCHAR(16)    NOT NULL,
    amount          NUMERIC(19, 4) NOT NULL,
    description     VARCHAR(500)   NOT NULL,
    entry_at        TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uk_ledger_tx_acc_type UNIQUE (transaction_id, account_id, entry_type)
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

CREATE INDEX IF NOT EXISTS idx_ledger_account_id ON ledger_entries (account_id);
CREATE INDEX IF NOT EXISTS idx_ledger_transaction_id ON ledger_entries (transaction_id);
CREATE INDEX IF NOT EXISTS idx_ledger_outbox_unpublished ON outbox_events (published, created_at);
