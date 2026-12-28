package io.libraryhub.migrationguard;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Checks MySQL migration scripts. In a test:
 *
 * <pre>{@code
 * new MigrationGuard().startingAfter("42").check(Path.of("src/main/resources/db/migration"));
 * }</pre>
 */
public final class MigrationGuard {

    /** Flyway names: V1__x.sql, V2.1__x.sql, V2_1__x.sql. */
    private static final Pattern VERSIONED = Pattern.compile("V([0-9]+(?:[._][0-9]+)*)__.*\\.sql", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNDO = Pattern.compile("U[0-9].*__.*\\.sql", Pattern.CASE_INSENSITIVE);

    private final Set<Rule> rules = EnumSet.allOf(Rule.class);
    private Version startingAfter; // null: check everything

    /** Skips scripts that production already has: those with this version or a lower one. */
    public MigrationGuard startingAfter(String version) {
        this.startingAfter = Version.parse(version);
        return this;
    }

    /** Turns rules off everywhere. For one statement, use a comment instead: {@code -- migration-guard: allow drop-column because ...} */
    public MigrationGuard without(Rule... unwanted) {
        Arrays.asList(unwanted).forEach(rules::remove);
        return this;
    }

    /** @throws AssertionError listing every finding, so that a test fails */
    public void check(Path folder) {
        List<Finding> findings = findings(folder);
        if (!findings.isEmpty()) {
            throw new AssertionError(report(findings));
        }
    }

    /** @param folder searched with its subfolders; every .sql file counts, except Flyway's undo scripts */
    public List<Finding> findings(Path folder) {
        if (!Files.isDirectory(folder)) { // a wrong path must not look like a clean result
            throw new IllegalArgumentException("Not a folder: " + folder.toAbsolutePath());
        }
        List<Path> scripts;
        try (Stream<Path> files = Files.walk(folder)) {
            scripts = files.filter(Files::isRegularFile).filter(this::isWanted).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<Finding> findings = new ArrayList<>();
        for (Path script : scripts) {
            try {
                findings.addAll(findingsIn(folder.relativize(script).toString(), Files.readString(script, StandardCharsets.UTF_8)));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read " + script + " as UTF-8", e);
            }
        }
        return findings;
    }

    /** Checks SQL text directly. The name is only used in findings. */
    public List<Finding> findingsIn(String name, String sql) {
        return new StatementChecker(name).check(SqlSplitter.split(name, sql)).stream()
                .filter(finding -> rules.contains(finding.rule())).toList();
    }

    private boolean isWanted(Path file) {
        String name = file.getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".sql") || UNDO.matcher(name).matches()) {
            return false;
        }
        Matcher versioned = VERSIONED.matcher(name);
        return startingAfter == null || !versioned.matches() || Version.parse(versioned.group(1)).compareTo(startingAfter) > 0;
    }

    static String report(List<Finding> findings) {
        return findings.size() + (findings.size() == 1 ? " risky migration statement" : " risky migration statements") + "\n\n"
                + findings.stream().map(Finding::toString).collect(Collectors.joining("\n\n"))
                + "\n\nIf a statement is safe here, say why in a comment above it:\n"
                + "    -- migration-guard: allow " + findings.get(0).rule().id() + " because ...\n";
    }

    /** Compares number by number, as Flyway does: 1.10 comes after 1.9, and 1.0 equals 1. */
    private record Version(List<BigInteger> parts) implements Comparable<Version> {

        static Version parse(String text) {
            if (!text.matches("[0-9]+([._][0-9]+)*")) {
                throw new IllegalArgumentException("Not a version: '" + text + "'");
            }
            return new Version(Arrays.stream(text.split("[._]")).map(BigInteger::new).toList());
        }

        @Override
        public int compareTo(Version other) {
            for (int i = 0; i < Math.max(parts.size(), other.parts.size()); i++) {
                int result = part(i).compareTo(other.part(i));
                if (result != 0) {
                    return result;
                }
            }
            return 0;
        }

        private BigInteger part(int index) {
            return index < parts.size() ? parts.get(index) : BigInteger.ZERO;
        }
    }
}
