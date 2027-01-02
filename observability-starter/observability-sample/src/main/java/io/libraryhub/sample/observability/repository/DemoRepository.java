package io.libraryhub.sample.observability.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DemoRepository {

    private final JdbcTemplate jdbc;

    DemoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertOrder() {
        Long id = jdbc.queryForObject("SELECT NEXT VALUE FOR order_number", Long.class);
        jdbc.update("INSERT INTO orders (id, status) VALUES (?, ?)", id, "NEW");
        return id;
    }

    /** Like a query without an index. */
    public void slowQuery() {
        jdbc.execute("CALL SLEEP(1500)");
    }
}
