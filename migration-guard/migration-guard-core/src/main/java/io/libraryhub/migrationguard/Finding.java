package io.libraryhub.migrationguard;

/** One risky statement. The line is where the statement begins. */
public record Finding(String file, int line, Rule rule, String table) {

    @Override
    public String toString() {
        return file + ":" + line + "  " + rule.id() + " on " + table + " (" + rule.kind().label() + ")\n"
                + "    " + rule.problem() + "\n"
                + "    Instead: " + rule.advice();
    }
}
