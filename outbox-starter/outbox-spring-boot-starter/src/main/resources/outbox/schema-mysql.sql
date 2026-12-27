-- Copy this into a Flyway or Liquibase migration. Times are UTC epoch milliseconds.
CREATE TABLE outbox_event (
    id              BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id        CHAR(36)     NOT NULL,
    topic           VARCHAR(249) NOT NULL,
    message_key     VARCHAR(128) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    payload         MEDIUMTEXT   NOT NULL,
    headers         TEXT,
    created_at_ms   BIGINT       NOT NULL,
    attempts        INT          NOT NULL,
    next_attempt_ms BIGINT       NOT NULL,
    published_at_ms BIGINT,
    last_error      VARCHAR(500)
) DEFAULT CHARSET = utf8mb4;

CREATE INDEX idx_outbox_due ON outbox_event (published_at_ms, id);
CREATE INDEX idx_outbox_key ON outbox_event (published_at_ms, topic, message_key, id);

CREATE TABLE outbox_lease (
    name     VARCHAR(20) NOT NULL PRIMARY KEY,
    owner    VARCHAR(36) NOT NULL,
    until_ms BIGINT      NOT NULL
);

CREATE TABLE inbox_event (
    consumer        VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_id        VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, -- binary: IDs may differ only by case
    processed_at_ms BIGINT       NOT NULL,
    PRIMARY KEY (consumer, event_id)
);

CREATE INDEX idx_inbox_processed ON inbox_event (processed_at_ms);
