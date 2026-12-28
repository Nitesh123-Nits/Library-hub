package io.libraryhub.migrationguard;

import io.libraryhub.migrationguard.Statement.Token;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits a MySQL script into statements. Knows comments, strings, quoted names, DELIMITER, and the bodies of procedures
 * and triggers, so that a semicolon or a keyword inside any of them is not misread.
 */
final class SqlSplitter {

    private static final Pattern ALLOW = Pattern.compile("migration-guard:\\s*allow\\s+([a-z-]+)(?:\\s+because\\s+(\\S.*))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELIMITER = Pattern.compile("\\GDELIMITER[ \\t]+(\\S+)[^\\n]*", Pattern.CASE_INSENSITIVE);
    private static final Set<String> BLOCK_ENDS = Set.of("IF", "LOOP", "WHILE", "REPEAT", "CASE");

    private final String file;
    private final String sql;
    private final List<Statement> statements = new ArrayList<>();
    private List<Token> tokens = new ArrayList<>();
    private Set<String> allowed = new HashSet<>();
    private int position;
    private int line = 1;
    private int statementLine;
    private String delimiter = ";";
    private boolean insideVersionComment;

    private SqlSplitter(String file, String sql) {
        this.file = file;
        this.sql = sql;
    }

    static List<Statement> split(String file, String sql) {
        return new SqlSplitter(file, sql).split();
    }

    private List<Statement> split() {
        while (position < sql.length()) {
            char c = sql.charAt(position);
            if (Character.isWhitespace(c) || c == '\uFEFF') {
                advance(1);
            } else if (c == '#' || at("--") && (position + 2 == sql.length() || Character.isWhitespace(sql.charAt(position + 2)))) {
                comment(indexOf("\n", position));
            } else if (at("/*!")) { // MySQL runs what is inside
                advance(3);
                while (position < sql.length() && Character.isDigit(sql.charAt(position))) {
                    advance(1);
                }
                insideVersionComment = true;
            } else if (insideVersionComment && at("*/")) {
                insideVersionComment = false;
                advance(2);
            } else if (at("/*")) {
                comment(Math.min(sql.length(), indexOf("*/", position + 2) + 2));
            } else if (tokens.isEmpty() && delimiterCommand()) {
                continue;
            } else if (at(delimiter) && !insideProcedureBody()) {
                advance(delimiter.length());
                finish();
            } else if (c == '\'' || c == '"' || c == '`') {
                quoted(c);
            } else if (isWord(c)) {
                int end = position;
                while (end < sql.length() && isWord(sql.charAt(end))) {
                    end++;
                }
                add(sql.substring(position, end), false, end);
            } else {
                add(String.valueOf(c), false, position + 1);
            }
        }
        finish();
        return statements;
    }

    private boolean delimiterCommand() {
        Matcher command = DELIMITER.matcher(sql);
        if (!command.find(position)) {
            return false;
        }
        delimiter = command.group(1);
        advance(command.end() - position);
        return true;
    }

    /** Without a DELIMITER command, the semicolons between BEGIN and END do not end the statement. */
    private boolean insideProcedureBody() {
        if (!delimiter.equals(";") || tokens.isEmpty() || !tokens.get(0).is("CREATE")
                || tokens.stream().limit(12).noneMatch(t -> t.is("PROCEDURE") || t.is("FUNCTION") || t.is("TRIGGER") || t.is("EVENT"))) {
            return false;
        }
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            boolean afterEnd = i > 0 && tokens.get(i - 1).is("END");
            if (token.is("BEGIN") || token.is("CASE") && !afterEnd) {
                depth++;
            } else if (token.is("END")) {
                String next = i + 1 < tokens.size() ? tokens.get(i + 1).text().toUpperCase(Locale.ROOT) : "";
                if (next.equals("CASE") || !BLOCK_ENDS.contains(next)) {
                    depth--;
                }
            }
        }
        return depth > 0;
    }

    private void quoted(char quote) {
        StringBuilder text = new StringBuilder();
        int end = position + 1;
        while (end < sql.length()) {
            char c = sql.charAt(end);
            if (c == '\\' && quote != '`' && end + 1 < sql.length()) {
                text.append(sql.charAt(end + 1));
                end += 2;
            } else if (c == quote && end + 1 < sql.length() && sql.charAt(end + 1) == quote) {
                text.append(quote);
                end += 2;
            } else if (c == quote) {
                break;
            } else {
                text.append(c);
                end++;
            }
        }
        add(text.toString(), true, Math.min(sql.length(), end + 1));
    }

    private void comment(int end) {
        Matcher allow = ALLOW.matcher(sql).region(position, end);
        while (allow.find()) {
            String id = allow.group(1).toLowerCase(Locale.ROOT);
            if (Arrays.stream(Rule.values()).noneMatch(rule -> rule.id().equals(id))) {
                throw new IllegalArgumentException(file + ":" + line + ": there is no rule '" + id + "' to allow");
            }
            if (allow.group(2) == null) {
                throw new IllegalArgumentException(file + ":" + line + ": give a reason: migration-guard: allow " + id + " because ...");
            }
            allowed.add(id);
        }
        advance(end - position);
    }

    private void add(String text, boolean quoted, int end) {
        if (tokens.isEmpty()) {
            statementLine = line;
        }
        tokens.add(new Token(text, quoted));
        advance(end - position);
    }

    private void finish() {
        if (!tokens.isEmpty()) {
            statements.add(new Statement(List.copyOf(tokens), statementLine, Set.copyOf(allowed)));
            tokens = new ArrayList<>();
            allowed = new HashSet<>();
        }
    }

    private void advance(int characters) {
        for (int end = position + characters; position < end; position++) {
            if (sql.charAt(position) == '\n') {
                line++;
            }
        }
    }

    private boolean at(String text) {
        return sql.startsWith(text, position);
    }

    private int indexOf(String text, int from) {
        int index = sql.indexOf(text, from);
        return index < 0 ? sql.length() : index;
    }

    /** Includes the characters of Flyway placeholders such as ${schema}. */
    private static boolean isWord(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '{' || c == '}' || c == '@';
    }
}
