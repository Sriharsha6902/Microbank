CREATE TABLE IF NOT EXISTS loans (
    loan_id              VARCHAR(64)    PRIMARY KEY,
    account_id           VARCHAR(64)    NOT NULL,
    principal_amount     NUMERIC(19, 4) NOT NULL,
    outstanding_balance  NUMERIC(19, 4) NOT NULL,
    annual_interest_rate NUMERIC(7, 4)  NOT NULL,
    tenure_months        INTEGER        NOT NULL,
    monthly_emi          NUMERIC(19, 4) NOT NULL,
    status               VARCHAR(24)    NOT NULL,
    created_at           TIMESTAMPTZ    NOT NULL,
    updated_at           TIMESTAMPTZ    NOT NULL,
    version              BIGINT         NOT NULL DEFAULT 0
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

CREATE INDEX IF NOT EXISTS idx_loans_account_id ON loans (account_id);
CREATE INDEX IF NOT EXISTS idx_loan_outbox_unpublished ON outbox_events (published, created_at);
