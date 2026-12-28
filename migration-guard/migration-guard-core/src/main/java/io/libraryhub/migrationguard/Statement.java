package io.libraryhub.migrationguard;

import java.util.List;
import java.util.Set;

/**
 * One SQL statement as tokens.
 *
 * @param allowed IDs of the rules that a comment on this statement switches off
 */
record Statement(List<Token> tokens, int line, Set<String> allowed) {

    /** @param quoted a string or a `name`, which is never a keyword */
    record Token(String text, boolean quoted) {

        boolean is(String keyword) {
            return !quoted && text.equalsIgnoreCase(keyword);
        }
    }

    boolean startsWith(String... keywords) {
        return Clause.startsWith(tokens, keywords);
    }
}
