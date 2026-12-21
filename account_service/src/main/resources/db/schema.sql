CREATE TABLE IF NOT EXISTS accounts (
    account_id           VARCHAR(64)    PRIMARY KEY,
    username             VARCHAR(100)   NOT NULL UNIQUE,
    first_name           VARCHAR(100)   NOT NULL,
    last_name            VARCHAR(100)   NOT NULL,
    contact_no           VARCHAR(30)    NOT NULL,
    alternate_contact_no VARCHAR(30),
    email                VARCHAR(255)   NOT NULL UNIQUE,
    balance              NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    version              BIGINT         NOT NULL DEFAULT 0
);
