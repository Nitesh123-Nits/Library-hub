-- Copy this into a Flyway or Liquibase migration. Times are UTC epoch milliseconds.
CREATE TABLE audit_log (
    chain_id       CHAR(64)     NOT NULL, -- SHA-256 of entity type and ID
    sequence_no    BIGINT       NOT NULL,
    occurred_at_ms BIGINT       NOT NULL,
    actor_type     VARCHAR(20)  NOT NULL,
    actor_id       VARCHAR(128) NOT NULL,
    action         VARCHAR(60)  NOT NULL,
    entity_type    VARCHAR(60)  NOT NULL,
    entity_id      VARCHAR(128) NOT NULL,
    reason         VARCHAR(500),
    correlation_id VARCHAR(128),
    changes        MEDIUMTEXT, -- text, not JSON: the database must not reformat signed content
    key_id         VARCHAR(32)  NOT NULL,
    previous_hash  CHAR(64)     NOT NULL,
    hash           CHAR(64)     NOT NULL,
    PRIMARY KEY (chain_id, sequence_no)
) DEFAULT CHARSET = utf8mb4;

CREATE INDEX idx_audit_actor ON audit_log (actor_type, actor_id, occurred_at_ms);
CREATE INDEX idx_audit_time ON audit_log (occurred_at_ms);

CREATE TABLE audit_chain (
    chain_id      CHAR(64) NOT NULL PRIMARY KEY,
    last_sequence BIGINT   NOT NULL,
    last_hash     CHAR(64) NOT NULL
) DEFAULT CHARSET = utf8mb4;

-- Then, as an administrator, stop the application from rewriting history:
-- GRANT SELECT, INSERT ON your_db.audit_log TO 'your_app'@'%';
-- GRANT SELECT, INSERT, UPDATE ON your_db.audit_chain TO 'your_app'@'%';
-- These only help if the user has no wider grant, such as UPDATE or DELETE on your_db.*
