package io.libraryhub.idempotency.store;

import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

class H2StoreTest extends AbstractJdbcStoreTest {

    @Override
    DataSource dataSource() {
        return new DriverManagerDataSource("jdbc:h2:mem:store;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
    }

    @Override
    String schema() {
        return "idempotency/schema-mysql.sql";
    }
}
