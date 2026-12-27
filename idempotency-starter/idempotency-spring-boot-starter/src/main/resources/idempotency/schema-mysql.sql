-- Copy this into a Flyway or Liquibase migration. Times are UTC epoch milliseconds, so no time zone can shift them.
CREATE TABLE idempotency_record (
    id                    CHAR(64)     NOT NULL PRIMARY KEY, -- SHA-256 of operation, caller and key
    operation             VARCHAR(200) NOT NULL,
    idempotency_key       VARCHAR(128) NOT NULL,             -- for support searches only
    request_hash          CHAR(64)     NOT NULL,
    status                VARCHAR(16)  NOT NULL,             -- IN_PROGRESS, COMPLETED, INTERRUPTED
    owner                 CHAR(36)     NOT NULL,
    locked_until_ms       BIGINT       NOT NULL,
    created_at_ms         BIGINT       NOT NULL,
    completed_at_ms       BIGINT,
    response_status       INT,
    response_content_type VARCHAR(255),
    response_location     VARCHAR(2048),
    response_body         MEDIUMBLOB
);

CREATE INDEX idx_idempotency_status_completed ON idempotency_record (status, completed_at_ms);
