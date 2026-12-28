package io.libraryhub.migrationguard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationGuardTest {

    private final MigrationGuard guard = new MigrationGuard();

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "ALTER TABLE loan MODIFY amount BIGINT                                  | change-column-type",
            "alter table loan change column amount amount bigint                    | change-column-type",
            "ALTER TABLE loan CHANGE amount total BIGINT                            | change-column-type,rename-column",
            "ALTER TABLE loan CHANGE amount total BIGINT, ALGORITHM=INPLACE, LOCK=NONE | rename-column",
            "ALTER TABLE loan DROP PRIMARY KEY                                      | drop-primary-key",
            "ALTER TABLE loan ADD CONSTRAINT fk FOREIGN KEY (c) REFERENCES customer (id) | add-foreign-key",
            "ALTER TABLE loan ADD FOREIGN KEY (c) REFERENCES customer (id)          | add-foreign-key",
            "ALTER TABLE loan ADD FULLTEXT INDEX ft (note)                          | add-fulltext-or-spatial-index",
            "CREATE FULLTEXT INDEX ft ON loan (note)                                | add-fulltext-or-spatial-index",
            "ALTER TABLE loan ADD COLUMN n INT NOT NULL AUTO_INCREMENT UNIQUE       | add-auto-increment-column,add-unique-index",
            "ALTER TABLE loan ADD c INT GENERATED ALWAYS AS (a + 1) STORED NOT NULL | add-stored-column",
            "ALTER TABLE loan ADD CONSTRAINT positive CHECK (amount > 0)            | add-check-constraint",
            "ALTER TABLE loan CONVERT TO CHARACTER SET utf8mb4                      | convert-character-set",
            "ALTER TABLE loan PARTITION BY HASH (id) PARTITIONS 4                   | change-partitioning",
            "ALTER TABLE loan REMOVE PARTITIONING                                   | change-partitioning",
            "ALTER TABLE loan ENGINE = MyISAM                                       | change-engine",
            "ALTER TABLE loan DROP COLUMN note                                      | drop-column",
            "ALTER TABLE loan DROP note, DROP INDEX i                               | drop-column",
            "ALTER TABLE loan DROP `key`                                            | drop-column",
            "ALTER TABLE loan RENAME COLUMN a TO b                                  | rename-column",
            "ALTER TABLE loan RENAME TO credit                                      | rename-table",
            "RENAME TABLE loan TO credit                                            | rename-table",
            "DROP TABLE IF EXISTS app.loan, customer                                | drop-table,drop-table",
            "ALTER TABLE loan ADD COLUMN c INT NOT NULL                             | add-required-column",
            "ALTER TABLE loan ADD COLUMN (a INT, b VARCHAR(5) NOT NULL)             | add-required-column",
            "ALTER TABLE loan ADD UNIQUE KEY u (a, b)                               | add-unique-index",
            "CREATE UNIQUE INDEX u ON loan (a)                                      | add-unique-index",
            "UPDATE loan SET status = 'where'                                       | change-all-rows",
            "DELETE FROM loan                                                       | change-all-rows",
            "TRUNCATE TABLE loan                                                    | truncate-table",
            "/*!50000 ALTER TABLE loan DROP COLUMN a */                             | drop-column"})
    void findsRiskyStatements(String sql, String rules) {
        assertThat(rulesIn(sql)).isEqualTo(rules);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ALTER TABLE loan ADD COLUMN c INT",
            "ALTER TABLE loan ADD COLUMN c INT NOT NULL DEFAULT 0 AFTER a",
            "ALTER TABLE loan ADD c INT AS (a + 1) VIRTUAL NOT NULL",
            "ALTER TABLE loan ADD INDEX i (a), ADD KEY k (b)",
            "CREATE INDEX i ON loan (a)",
            "ALTER TABLE loan ADD CHECK (a > 0) NOT ENFORCED",
            "ALTER TABLE loan DROP INDEX i, DROP FOREIGN KEY f, RENAME INDEX a TO b, DROP CHECK c",
            "ALTER TABLE loan DROP PRIMARY KEY, ADD PRIMARY KEY (id, day)",
            "ALTER TABLE loan MODIFY a VARCHAR(200), ALGORITHM=INPLACE, LOCK=NONE",
            "ALTER TABLE loan MODIFY a VARCHAR(200), ALGORITHM INSTANT",
            "ALTER TABLE loan ALTER COLUMN a SET DEFAULT 5, COMMENT 'DROP COLUMN a, MODIFY b'",
            "ALTER TABLE loan ENGINE=InnoDB",
            "ALTER TABLE loan CHARACTER SET = utf8mb4",
            "UPDATE loan SET a = 1 WHERE id = 5",
            "DELETE FROM loan LIMIT 1000",
            "INSERT INTO loan (note) VALUES ('; DROP TABLE loan;'), (\"it''s \\\" fine\")",
            "SET foreign_key_checks = 0; ALTER TABLE loan ADD FOREIGN KEY (c) REFERENCES customer (id); SET foreign_key_checks = 1",
            "-- DROP TABLE loan;\n# DROP TABLE loan;\n/* DROP TABLE loan; */ SELECT 1",
            "CREATE TABLE IF NOT EXISTS app.`new` (id INT); ALTER TABLE New DROP COLUMN a, MODIFY b INT; DROP TABLE new",
            "CREATE TEMPORARY TABLE t (id INT); UPDATE t SET id = 1; TRUNCATE t",
            "CREATE TRIGGER t BEFORE INSERT ON loan FOR EACH ROW BEGIN IF NEW.a THEN SET NEW.b = CASE NEW.c WHEN 1 THEN 2 END; END IF; UPDATE x SET a = 1; END; SELECT 1",
            "DELIMITER //\nCREATE PROCEDURE p() BEGIN DELETE FROM loan; END//\nDELIMITER ;\nSELECT 1;",
            ""})
    void leavesSafeStatementsAlone(String sql) {
        assertThat(rulesIn(sql)).isEmpty();
    }

    @Test
    void foreignKeyChecksCountOnlyWhileTheyAreOff() {
        assertThat(rulesIn("SET foreign_key_checks = 0; SET foreign_key_checks = 1; ALTER TABLE a ADD FOREIGN KEY (c) REFERENCES b (id)"))
                .isEqualTo("add-foreign-key");
    }

    @Test
    void reportsTheLineOfTheStatement() {
        List<Finding> findings = guard.findingsIn("V7__x.sql", "SELECT 'a\nb';\n\n/* two\nlines */\nALTER TABLE `my loan`\n  DROP COLUMN a;\nDROP TABLE b;");
        assertThat(findings).extracting(Finding::line).isEqualTo(List.of(6, 8));
        assertThat(findings.get(0).table()).isEqualTo("my loan");
        assertThat(findings.get(0).toString()).startsWith("V7__x.sql:6  drop-column on my loan (breaks the running version)");
    }

    @Test
    void aCommentWithAReasonAllowsOneRuleOnOneStatement() {
        String allow = "-- migration-guard: allow drop-column because release 12 stopped using it\n";
        assertThat(rulesIn(allow + "ALTER TABLE loan DROP COLUMN a;")).isEmpty();
        assertThat(rulesIn(allow + "ALTER TABLE loan DROP COLUMN a, MODIFY b INT;")).isEqualTo("change-column-type");
        assertThat(rulesIn(allow + "ALTER TABLE loan DROP COLUMN a; ALTER TABLE loan DROP COLUMN b;")).isEqualTo("drop-column");
        assertThatThrownBy(() -> rulesIn("SELECT 1;\n-- migration-guard: allow drop-column\nDROP TABLE a")).hasMessage("x.sql:2: give a reason: migration-guard: allow drop-column because ...");
        assertThatThrownBy(() -> rulesIn("-- migration-guard: allow drop-colum because typo")).hasMessageContaining("no rule 'drop-colum'");
    }

    @Test
    void checksAFolderFromAVersionOn(@TempDir Path folder) throws IOException {
        Files.createDirectories(folder.resolve("later"));
        write(folder, "V1__old.sql", "DROP TABLE a");
        write(folder, "V1_9__old.sql", "DROP TABLE a");
        write(folder, "V1.10__new.sql", "DROP TABLE b");
        write(folder, "later/V2__new.sql", "DROP TABLE c");
        write(folder, "R__view.sql", "DROP TABLE d");
        write(folder, "U2__undo.sql", "DROP TABLE e");
        write(folder, "readme.txt", "DROP TABLE f");

        assertThat(guard.findings(folder)).hasSize(5);
        assertThat(guard.startingAfter("1.9").findings(folder)).extracting(Finding::table).containsExactlyInAnyOrder("b", "c", "d");
        assertThatThrownBy(() -> guard.check(folder)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("3 risky migration statements").hasMessageContaining("allow drop-table because ...");
        guard.without(Rule.DROP_TABLE).check(folder);
    }

    @Test
    void aWrongPathOrVersionIsAnErrorNotACleanResult(@TempDir Path folder) {
        assertThatThrownBy(() -> guard.check(folder.resolve("missing"))).hasMessageContaining("Not a folder");
        assertThatThrownBy(() -> guard.startingAfter("latest")).hasMessageContaining("Not a version");
    }

    @Test
    void commandLine(@TempDir Path folder) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream print = new PrintStream(out);
        write(folder, "V3__x.sql", "DROP TABLE a");
        assertThat(Main.run(new String[]{folder.toString()}, print, print)).isEqualTo(1);
        assertThat(Main.run(new String[]{folder.toString(), "--starting-after", "3"}, print, print)).isZero();
        assertThat(Main.run(new String[]{folder + "x"}, print, print)).isEqualTo(2);
        assertThat(Main.run(new String[]{}, print, print)).isEqualTo(2);
        assertThat(out.toString()).contains("drop-table on a", "No risky migration statements", "Not a folder", "Usage:");
    }

    private String rulesIn(String sql) {
        return guard.findingsIn("x.sql", sql).stream().map(finding -> finding.rule().id()).collect(Collectors.joining(","));
    }

    private static void write(Path folder, String name, String sql) throws IOException {
        Files.writeString(folder.resolve(name), sql);
    }
}
