package io.libraryhub.outbox;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Clock;

class JdbcInbox implements Inbox {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    JdbcInbox(DataSource dataSource, PlatformTransactionManager transactionManager, Clock clock) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public boolean processOnce(String consumer, String eventId, Runnable work) {
        if (consumer == null || consumer.isBlank() || eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("consumer and eventId are required");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Inbox.processOnce opens its own transaction: remove @Transactional from the listener");
        }
        return Boolean.TRUE.equals(transaction.execute(status -> {
            try {
                // A second delivery at the same moment waits here until the first commits or rolls back
                jdbc.update("INSERT INTO inbox_event (consumer, event_id, processed_at_ms) VALUES (?, ?, ?)",
                        consumer, eventId, clock.millis());
            } catch (DuplicateKeyException e) {
                status.setRollbackOnly();
                return false;
            }
            work.run();
            return true;
        }));
    }

    int deleteBefore(long cutoff) {
        return jdbc.update("DELETE FROM inbox_event WHERE processed_at_ms < ?", cutoff);
    }
}
