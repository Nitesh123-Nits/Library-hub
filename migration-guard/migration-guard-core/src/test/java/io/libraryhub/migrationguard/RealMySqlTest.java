package io.libraryhub.migrationguard;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Asks MySQL itself. LOCK=NONE makes it refuse whatever would block writes, so every locking rule must be refused, and
 * everything this library leaves alone must be accepted.
 */
@Testcontainers(disabledWithoutDocker = true)
class RealMySqlTest {

    private static final List<String> BLOCKING = List.of(
            "ALTER TABLE loan MODIFY amount DECIMAL(20, 4)",
            "ALTER TABLE loan CHANGE amount amount BIGINT",
            "ALTER TABLE loan DROP PRIMARY KEY",
            "ALTER TABLE loan ADD CONSTRAINT fk FOREIGN KEY (customer_id) REFERENCES customer (id)",
            "ALTER TABLE loan ADD FULLTEXT INDEX ft (note)",
            "ALTER TABLE loan ADD SPATIAL INDEX sp (place)",
            "ALTER TABLE customer ADD COLUMN n INT NOT NULL AUTO_INCREMENT, ADD KEY k (n)",
            "ALTER TABLE loan ADD COLUMN doubled INT AS (days * 2) STORED",
            "ALTER TABLE loan ADD CONSTRAINT positive CHECK (days > 0)",
            "ALTER TABLE loan CONVERT TO CHARACTER SET latin1",
            "ALTER TABLE customer PARTITION BY HASH (id) PARTITIONS 4",
            "ALTER TABLE parted REMOVE PARTITIONING",
            "ALTER TABLE customer ENGINE = MyISAM");

    private static final List<String> ONLINE = List.of(
            "ALTER TABLE loan ADD COLUMN c INT",
            "ALTER TABLE loan ADD COLUMN c INT NOT NULL DEFAULT 0 AFTER id",
            "ALTER TABLE loan ADD COLUMN c INT AS (days * 2) VIRTUAL",
            "ALTER TABLE loan ADD INDEX i (days)",
            "ALTER TABLE loan ADD UNIQUE INDEX u (days)",
            "ALTER TABLE loan ADD CHECK (days > 0) NOT ENFORCED",
            "ALTER TABLE loan DROP PRIMARY KEY, ADD PRIMARY KEY (id, customer_id)",
            "ALTER TABLE loan DROP COLUMN days",
            "ALTER TABLE loan RENAME COLUMN days TO tenure",
            "ALTER TABLE loan ALTER COLUMN days SET DEFAULT 5",
            "ALTER TABLE loan CHARACTER SET = latin1",
            "ALTER TABLE loan ENGINE = InnoDB",
            "ALTER TABLE loan MODIFY note VARCHAR(60)");

    @ParameterizedTest
    @ValueSource(strings = {"mysql:8.0", "mysql:8.4"})
    void mySqlAgreesWithTheLockingRules(String image) throws SQLException {
        Set<String> wrong = new TreeSet<>();
        Set<Rule> proven = EnumSet.noneOf(Rule.class);
        try (MySQLContainer<?> mysql = new MySQLContainer<>(image)) {
            mysql.start();
            try (Connection connection = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())) {
                for (String sql : BLOCKING) {
                    if (runsOnline(connection, sql)) {
                        wrong.add("MySQL can do this online: " + sql);
                    }
                    List<Rule> found = locksFoundIn(sql);
                    if (found.isEmpty()) {
                        wrong.add("Not found: " + sql);
                    }
                    proven.addAll(found);
                }
                for (String sql : ONLINE) {
                    if (!runsOnline(connection, sql)) {
                        wrong.add("MySQL cannot do this online: " + sql);
                    }
                    if (!sql.contains("MODIFY") && !locksFoundIn(sql).isEmpty()) {
                        wrong.add("Found although harmless: " + sql);
                    }
                }
                // The documented way around the foreign key copy
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SET foreign_key_checks = 0");
                }
                if (!runsOnline(connection, BLOCKING.get(3))) {
                    wrong.add("Foreign key is not online even with foreign_key_checks = 0");
                }
            }
        }
        assertThat(wrong).isEmpty();
        assertThat(proven).as("every locking rule has been tried").isEqualTo(EnumSet.copyOf(
                Arrays.stream(Rule.values()).filter(rule -> rule.kind() == Rule.Kind.LOCKS).toList()));
    }

    private static List<Rule> locksFoundIn(String sql) {
        return new MigrationGuard().findingsIn("x", sql).stream().map(Finding::rule).filter(rule -> rule.kind() == Rule.Kind.LOCKS).toList();
    }

    private static boolean runsOnline(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS loan, customer, parted");
            statement.execute("CREATE TABLE customer (id INT NOT NULL PRIMARY KEY, name VARCHAR(50))");
            statement.execute("CREATE TABLE parted (id INT NOT NULL PRIMARY KEY) PARTITION BY HASH (id) PARTITIONS 2");
            statement.execute("CREATE TABLE loan (id INT NOT NULL PRIMARY KEY, customer_id INT NOT NULL, amount DECIMAL(10, 2), days INT,"
                    + " note VARCHAR(50), place POINT NOT NULL SRID 0, KEY (customer_id)) CHARACTER SET utf8mb4");
            // PARTITION clauses take no comma before them, so the promise goes first
            String table = sql.split(" ")[2];
            String change = sql.substring(sql.indexOf(table) + table.length());
            try {
                statement.execute("ALTER TABLE " + table + (change.contains("PARTITION")
                        ? " ALGORITHM=INPLACE, LOCK=NONE" + change : change + ", LOCK=NONE"));
                return true;
            } catch (SQLException e) {
                if (e.getErrorCode() == 1845 || e.getErrorCode() == 1846) { // algorithm or lock not supported
                    return false;
                }
                throw new SQLException("Unexpected error for: " + sql, e);
            }
        }
    }
}
