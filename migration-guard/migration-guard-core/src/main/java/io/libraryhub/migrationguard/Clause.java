package io.libraryhub.migrationguard;

import io.libraryhub.migrationguard.Statement.Token;

import java.util.ArrayList;
import java.util.List;

/** Helpers for reading tokens. */
final class Clause {

    private Clause() {
    }

    static boolean startsWith(List<Token> tokens, String... keywords) {
        if (tokens.size() < keywords.length) {
            return false;
        }
        for (int i = 0; i < keywords.length; i++) {
            if (!tokens.get(i).is(keywords[i])) {
                return false;
            }
        }
        return true;
    }

    /** Whether the keywords follow each other anywhere, outside brackets. */
    static boolean contains(List<Token> tokens, String... keywords) {
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            depth += bracket(tokens.get(i));
            if (depth == 0 && startsWith(tokens.subList(i, tokens.size()), keywords)) {
                return true;
            }
        }
        return false;
    }

    static List<List<Token>> splitAtCommas(List<Token> tokens) {
        List<List<Token>> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < tokens.size(); i++) {
            depth += bracket(tokens.get(i));
            if (depth == 0 && tokens.get(i).is(",")) {
                parts.add(tokens.subList(start, i));
                start = i + 1;
            }
        }
        parts.add(tokens.subList(start, tokens.size()));
        return parts;
    }

    private static int bracket(Token token) {
        return token.is("(") ? 1 : token.is(")") ? -1 : 0;
    }

    /** Reads "table", "schema.table" and the quoted forms. */
    record Name(String text, int end) {

        static Name at(List<Token> tokens, int index) {
            if (index >= tokens.size()) {
                return new Name("?", tokens.size());
            }
            int last = index;
            while (last + 2 < tokens.size() && tokens.get(last + 1).is(".")) {
                last += 2;
            }
            return new Name(tokens.get(last).text(), last + 1);
        }
    }
}
