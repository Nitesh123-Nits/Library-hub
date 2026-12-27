package io.libraryhub.audit;

import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

class H2AuditTrailTest extends AbstractAuditTrailTest {

    @Override
    DataSource dataSource() {
        return new DriverManagerDataSource("jdbc:h2:mem:audit;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=20000");
    }

    @Override
    String schema() {
        return "audit-trail/schema-mysql.sql";
    }
}
