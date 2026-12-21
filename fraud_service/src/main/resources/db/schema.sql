CREATE TABLE IF NOT EXISTS fraud_alerts (
    transaction_id  VARCHAR(64)    PRIMARY KEY,
    event_id        VARCHAR(64)    NOT NULL,
    from_account_id VARCHAR(64),
    to_account_id   VARCHAR(64),
    amount          NUMERIC(19, 4) NOT NULL,
    risk_score      INTEGER        NOT NULL,
    ml_probability  NUMERIC(7, 6)  NOT NULL,
    model_source    VARCHAR(32)    NOT NULL,
    reason          VARCHAR(500)   NOT NULL,
    features_json   TEXT           NOT NULL,
    flagged         BOOLEAN        NOT NULL,
    confirmed_fraud BOOLEAN,
    occurred_at     TIMESTAMPTZ    NOT NULL
);

CREATE TABLE IF NOT EXISTS fraud_tx_events (
    id              VARCHAR(64)    PRIMARY KEY,
    from_account_id VARCHAR(64)    NOT NULL,
    to_account_id   VARCHAR(64),
    amount          NUMERIC(19, 4) NOT NULL,
    occurred_at     TIMESTAMPTZ    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_fraud_alerts_flagged ON fraud_alerts (flagged, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_fraud_tx_account_time ON fraud_tx_events (from_account_id, occurred_at DESC);
