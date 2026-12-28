package io.libraryhub.migrationguard;

import java.util.Locale;

/** What is looked for. The effects on locking are those of MySQL 8 with InnoDB. */
public enum Rule {

    // ---- blocks writes to the table for as long as the change takes

    CHANGE_COLUMN_TYPE(Kind.LOCKS,
            "Changing a column can copy the whole table, and nobody can write to it meanwhile. Whether it does depends on the old type.",
            "Add \", ALGORITHM=INPLACE, LOCK=NONE\". MySQL then refuses at once instead of blocking, in your test database too. "
                    + "If it refuses, add a new column, copy the data in small batches, switch the code, and drop the old column later."),
    DROP_PRIMARY_KEY(Kind.LOCKS,
            "Dropping the primary key copies the whole table and blocks writes.",
            "Drop it and add the new one in the same ALTER TABLE, which can run online."),
    ADD_FOREIGN_KEY(Kind.LOCKS,
            "Adding a foreign key copies the whole table and blocks writes, unless foreign_key_checks is off.",
            "Use an online schema change tool, or leave the key out and check the data with a job. "
                    + "With SET foreign_key_checks = 0 it runs online, but rows that already break the key are not noticed."),
    ADD_FULLTEXT_OR_SPATIAL_INDEX(Kind.LOCKS,
            "Building a FULLTEXT or SPATIAL index blocks writes.",
            "Run it when nobody writes to the table, or use an online schema change tool."),
    ADD_AUTO_INCREMENT_COLUMN(Kind.LOCKS,
            "Adding an AUTO_INCREMENT column rewrites the table and blocks writes.",
            "Create a new table with the column, copy the data in small batches, and switch."),
    ADD_STORED_COLUMN(Kind.LOCKS,
            "Adding a STORED generated column copies the whole table and blocks writes.",
            "Use a VIRTUAL column. It is added at once, and it can be indexed."),
    ADD_CHECK_CONSTRAINT(Kind.LOCKS,
            "Adding a CHECK constraint copies the whole table and blocks writes.",
            "Add it as NOT ENFORCED if you only document the rule, or check it in the application, or use an online schema change tool."),
    CONVERT_CHARACTER_SET(Kind.LOCKS,
            "CONVERT TO CHARACTER SET rewrites the table and blocks writes.",
            "Use an online schema change tool. For new columns only, change the table's default instead: ALTER TABLE t CHARACTER SET = utf8mb4."),
    CHANGE_PARTITIONING(Kind.LOCKS,
            "Partitioning a table, or removing its partitions, copies the whole table and blocks writes.",
            "Use an online schema change tool."),
    CHANGE_ENGINE(Kind.LOCKS,
            "Changing the storage engine copies the whole table and blocks writes.",
            "Use an online schema change tool."),

    // ---- breaks the version that still runs while the new one is being deployed

    DROP_COLUMN(Kind.BREAKS_OLD_VERSION,
            "The running version may still read or write this column, and fails until it is replaced.",
            "First release code that no longer uses the column. Drop it in a later release."),
    RENAME_COLUMN(Kind.BREAKS_OLD_VERSION,
            "The running version still uses the old name. A rollback would then need the old name again.",
            "Add the new column, write to both, copy the old data, switch reads, and drop the old column in a later release."),
    DROP_TABLE(Kind.BREAKS_OLD_VERSION,
            "The running version may still use this table, and its data is gone.",
            "First release code that no longer uses the table. Take a backup, and drop it in a later release."),
    RENAME_TABLE(Kind.BREAKS_OLD_VERSION,
            "The running version still uses the old name.",
            "Rename, and create a view with the old name in the same release. Drop the view in a later release."),
    ADD_REQUIRED_COLUMN(Kind.BREAKS_OLD_VERSION,
            "The running version does not know this NOT NULL column without a default, so its inserts fail.",
            "Give it a DEFAULT, or make it NULL now and NOT NULL in a later release."),

    // ---- can fail or lose data

    ADD_UNIQUE_INDEX(Kind.RISKS_DATA,
            "This fails halfway through the deployment if the table already has duplicates.",
            "Look for duplicates in production first (GROUP BY ... HAVING COUNT(*) > 1), then allow this statement."),
    CHANGE_ALL_ROWS(Kind.RISKS_DATA,
            "UPDATE or DELETE without WHERE or LIMIT touches every row in one transaction: it locks them all, and replicas fall behind.",
            "Change the rows in small batches from a job, each in its own transaction."),
    TRUNCATE_TABLE(Kind.RISKS_DATA,
            "TRUNCATE removes every row at once and cannot be rolled back.",
            "Make sure that is meant, then allow this statement.");

    /** Why a rule matters. */
    public enum Kind {
        LOCKS("blocks writes"), BREAKS_OLD_VERSION("breaks the running version"), RISKS_DATA("may fail or lose data");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final Kind kind;
    private final String problem;
    private final String advice;

    Rule(Kind kind, String problem, String advice) {
        this.kind = kind;
        this.problem = problem;
        this.advice = advice;
    }

    public Kind kind() {
        return kind;
    }

    public String problem() {
        return problem;
    }

    public String advice() {
        return advice;
    }

    /** The name used in SQL comments, such as "drop-column". */
    public String id() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
