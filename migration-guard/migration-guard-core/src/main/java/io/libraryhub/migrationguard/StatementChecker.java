package io.libraryhub.migrationguard;

import io.libraryhub.migrationguard.Clause.Name;
import io.libraryhub.migrationguard.Statement.Token;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Applies the rules to the statements of one script, in order. */
final class StatementChecker {

    private final String file;
    private final List<Finding> findings = new ArrayList<>();
    /** Tables this script created itself: they are empty, and no running version knows them. */
    private final Set<String> newTables = new HashSet<>();
    private boolean foreignKeyChecksOff;

    StatementChecker(String file) {
        this.file = file;
    }

    List<Finding> check(List<Statement> statements) {
        statements.forEach(this::check);
        return findings;
    }

    private void check(Statement statement) {
        List<Token> tokens = statement.tokens();
        if (statement.startsWith("CREATE")) {
            create(statement, tokens);
        } else if (statement.startsWith("ALTER", "TABLE")) {
            alterTable(statement, tokens);
        } else if (statement.startsWith("DROP", "TABLE")) {
            int first = statement.startsWith("DROP", "TABLE", "IF", "EXISTS") ? 4 : 2;
            for (List<Token> table : Clause.splitAtCommas(tokens.subList(first, tokens.size()))) {
                report(statement, Rule.DROP_TABLE, Name.at(table, 0).text());
            }
        } else if (statement.startsWith("RENAME", "TABLE")) {
            for (List<Token> pair : Clause.splitAtCommas(tokens.subList(2, tokens.size()))) {
                report(statement, Rule.RENAME_TABLE, Name.at(pair, 0).text());
            }
        } else if (statement.startsWith("TRUNCATE")) {
            report(statement, Rule.TRUNCATE_TABLE, Name.at(tokens, statement.startsWith("TRUNCATE", "TABLE") ? 2 : 1).text());
        } else if (statement.startsWith("UPDATE") || statement.startsWith("DELETE")) {
            changeRows(statement, tokens);
        } else if (statement.startsWith("SET")) {
            foreignKeyChecks(tokens);
        }
    }

    private void create(Statement statement, List<Token> tokens) {
        int table = indexOf(tokens, "TABLE");
        int index = indexOf(tokens, "INDEX");
        if (table > 0 && table <= 2) { // CREATE [TEMPORARY] TABLE [IF NOT EXISTS]
            int name = Clause.startsWith(tokens.subList(table + 1, tokens.size()), "IF", "NOT", "EXISTS") ? table + 4 : table + 1;
            newTables.add(key(Name.at(tokens, name).text()));
        } else if (index > 0 && index <= 2) {
            int on = indexOf(tokens, "ON");
            String tableName = Name.at(tokens, on + 1).text();
            if (tokens.get(1).is("UNIQUE")) {
                report(statement, Rule.ADD_UNIQUE_INDEX, tableName);
            } else if (tokens.get(1).is("FULLTEXT") || tokens.get(1).is("SPATIAL")) {
                reportLock(statement, Rule.ADD_FULLTEXT_OR_SPATIAL_INDEX, tableName);
            }
        }
    }

    private void alterTable(Statement statement, List<Token> tokens) {
        Name table = Name.at(tokens, 2);
        List<Token> changes = tokens.subList(table.end(), tokens.size());
        List<List<Token>> clauses = Clause.splitAtCommas(changes);
        Set<Rule> rules = EnumSet.noneOf(Rule.class);
        boolean addsPrimaryKey = false;
        for (List<Token> clause : clauses) {
            addsPrimaryKey |= Clause.startsWith(clause, "ADD") && Clause.contains(clause, "PRIMARY", "KEY");
            alterClause(clause, rules);
        }
        if (addsPrimaryKey) {
            rules.remove(Rule.DROP_PRIMARY_KEY);
        }
        for (Rule rule : rules) {
            if (rule.kind() == Rule.Kind.LOCKS) {
                reportLock(statement, rule, table.text());
            } else {
                report(statement, rule, table.text());
            }
        }
    }

    private void alterClause(List<Token> clause, Set<Rule> rules) {
        if (clause.isEmpty()) {
            return;
        }
        if (Clause.startsWith(clause, "ADD")) {
            add(clause.subList(1, clause.size()), rules);
        } else if (Clause.startsWith(clause, "DROP")) {
            drop(clause.subList(1, clause.size()), rules);
        } else if (Clause.startsWith(clause, "MODIFY")) {
            rules.add(Rule.CHANGE_COLUMN_TYPE);
        } else if (Clause.startsWith(clause, "CHANGE")) {
            rules.add(Rule.CHANGE_COLUMN_TYPE);
            int oldName = clause.size() > 1 && clause.get(1).is("COLUMN") ? 2 : 1;
            if (oldName + 1 < clause.size() && !clause.get(oldName).text().equalsIgnoreCase(clause.get(oldName + 1).text())) {
                rules.add(Rule.RENAME_COLUMN);
            }
        } else if (Clause.startsWith(clause, "RENAME", "COLUMN")) {
            rules.add(Rule.RENAME_COLUMN);
        } else if (Clause.startsWith(clause, "RENAME") && !Clause.startsWith(clause, "RENAME", "INDEX") && !Clause.startsWith(clause, "RENAME", "KEY")) {
            rules.add(Rule.RENAME_TABLE);
        } else if (Clause.startsWith(clause, "CONVERT", "TO")) {
            rules.add(Rule.CONVERT_CHARACTER_SET);
        } else if (Clause.startsWith(clause, "ENGINE") && !clause.get(clause.size() - 1).text().equalsIgnoreCase("InnoDB")) {
            rules.add(Rule.CHANGE_ENGINE);
        }
        if (Clause.contains(clause, "PARTITION", "BY") || Clause.contains(clause, "REMOVE", "PARTITIONING")) {
            rules.add(Rule.CHANGE_PARTITIONING);
        }
    }

    private void add(List<Token> added, Set<Rule> rules) {
        List<Token> body = Clause.startsWith(added, "CONSTRAINT") ? afterConstraintName(added) : added;
        if (Clause.startsWith(body, "FOREIGN", "KEY")) {
            if (!foreignKeyChecksOff) {
                rules.add(Rule.ADD_FOREIGN_KEY);
            }
        } else if (Clause.startsWith(body, "CHECK")) {
            if (!Clause.contains(body, "NOT", "ENFORCED")) {
                rules.add(Rule.ADD_CHECK_CONSTRAINT);
            }
        } else if (Clause.startsWith(body, "UNIQUE")) {
            rules.add(Rule.ADD_UNIQUE_INDEX);
        } else if (Clause.startsWith(body, "FULLTEXT") || Clause.startsWith(body, "SPATIAL")) {
            rules.add(Rule.ADD_FULLTEXT_OR_SPATIAL_INDEX);
        } else if (!Clause.startsWith(body, "INDEX") && !Clause.startsWith(body, "KEY") && !Clause.startsWith(body, "PRIMARY")
                && !Clause.startsWith(body, "PARTITION")) {
            List<Token> column = Clause.startsWith(body, "COLUMN") ? body.subList(1, body.size()) : body;
            if (!column.isEmpty() && column.get(0).is("(")) { // ADD COLUMN (a INT, b INT)
                Clause.splitAtCommas(column.subList(1, column.size() - 1)).forEach(one -> addColumn(one, rules));
            } else {
                addColumn(column, rules);
            }
        }
    }

    private static List<Token> afterConstraintName(List<Token> added) {
        int next = 1;
        while (next < added.size() && !(added.get(next).is("FOREIGN") || added.get(next).is("CHECK") || added.get(next).is("UNIQUE")
                || added.get(next).is("PRIMARY"))) {
            next++;
        }
        return added.subList(next, added.size());
    }

    private static void addColumn(List<Token> column, Set<Rule> rules) {
        boolean generated = Clause.contains(column, "AS");
        if (Clause.contains(column, "AUTO_INCREMENT")) {
            rules.add(Rule.ADD_AUTO_INCREMENT_COLUMN);
        } else if (generated) {
            if (Clause.contains(column, "STORED")) {
                rules.add(Rule.ADD_STORED_COLUMN);
            }
        } else if (Clause.contains(column, "NOT", "NULL") && !Clause.contains(column, "DEFAULT")) {
            rules.add(Rule.ADD_REQUIRED_COLUMN);
        }
        if (Clause.contains(column, "UNIQUE")) {
            rules.add(Rule.ADD_UNIQUE_INDEX);
        }
    }

    private static void drop(List<Token> dropped, Set<Rule> rules) {
        if (Clause.startsWith(dropped, "PRIMARY", "KEY")) {
            rules.add(Rule.DROP_PRIMARY_KEY);
        } else if (!Clause.startsWith(dropped, "INDEX") && !Clause.startsWith(dropped, "KEY") && !Clause.startsWith(dropped, "FOREIGN")
                && !Clause.startsWith(dropped, "CONSTRAINT") && !Clause.startsWith(dropped, "CHECK") && !Clause.startsWith(dropped, "PARTITION")) {
            rules.add(Rule.DROP_COLUMN);
        }
    }

    private void changeRows(Statement statement, List<Token> tokens) {
        if (Clause.contains(tokens, "WHERE") || Clause.contains(tokens, "LIMIT") || Clause.contains(tokens, "JOIN")) {
            return;
        }
        int name = statement.startsWith("DELETE") ? indexOf(tokens, "FROM") + 1 : 1;
        report(statement, Rule.CHANGE_ALL_ROWS, Name.at(tokens, name).text());
    }

    private void foreignKeyChecks(List<Token> tokens) {
        for (int i = 0; i + 2 < tokens.size(); i++) {
            if (tokens.get(i).text().toLowerCase(Locale.ROOT).endsWith("foreign_key_checks") && tokens.get(i + 1).is("=")) {
                foreignKeyChecksOff = tokens.get(i + 2).text().equals("0") || tokens.get(i + 2).is("OFF");
            }
        }
    }

    /** MySQL refuses a statement that cannot keep a promise it makes, so the promise is as good as a proof. */
    private void reportLock(Statement statement, Rule rule, String table) {
        if (!promises(statement.tokens(), "LOCK", "NONE") && !promises(statement.tokens(), "ALGORITHM", "INSTANT")) {
            report(statement, rule, table);
        }
    }

    private static boolean promises(List<Token> tokens, String option, String value) {
        return Clause.contains(tokens, option, "=", value) || Clause.contains(tokens, option, value);
    }

    private void report(Statement statement, Rule rule, String table) {
        if (!newTables.contains(key(table)) && !statement.allowed().contains(rule.id())) {
            findings.add(new Finding(file, statement.line(), rule, table));
        }
    }

    private static int indexOf(List<Token> tokens, String keyword) {
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).is(keyword)) {
                return i;
            }
        }
        return -1;
    }

    private static String key(String table) {
        return table.toLowerCase(Locale.ROOT);
    }
}
