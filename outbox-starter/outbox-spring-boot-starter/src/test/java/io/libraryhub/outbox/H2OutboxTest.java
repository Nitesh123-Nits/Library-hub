package io.libraryhub.outbox;

import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

class H2OutboxTest extends AbstractOutboxTest {

    @Override
    DataSource dataSource() {
        return new DriverManagerDataSource("jdbc:h2:mem:outbox;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=20000");
    }

    @Override
    String schema() {
        return "outbox/schema-mysql.sql";
    }
}
