CREATE TABLE IF NOT EXISTS notification_events (
    event_id     VARCHAR(128) PRIMARY KEY,
    topic        VARCHAR(64)  NOT NULL,
    recipient    VARCHAR(255) NOT NULL,
    subject      VARCHAR(255) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL
);
