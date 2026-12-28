package io.libraryhub.migrationguard;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;

/** Command line: exits with 0 when clean, 1 with findings, 2 when it could not check. */
public final class Main {

    private static final String USAGE = "Usage: java -jar migration-guard-core.jar <folder with .sql files> [--starting-after <version>]";

    private Main() {
    }

    public static void main(String[] arguments) {
        System.exit(run(arguments, System.out, System.err));
    }

    static int run(String[] arguments, PrintStream out, PrintStream err) {
        boolean withVersion = arguments.length == 3 && arguments[1].equals("--starting-after");
        if (arguments.length != 1 && !withVersion) {
            err.println(USAGE);
            return 2;
        }
        try {
            MigrationGuard guard = new MigrationGuard();
            if (withVersion) {
                guard.startingAfter(arguments[2]);
            }
            List<Finding> findings = guard.findings(Path.of(arguments[0]));
            out.println(findings.isEmpty() ? "No risky migration statements" : MigrationGuard.report(findings));
            return findings.isEmpty() ? 0 : 1;
        } catch (RuntimeException e) {
            err.println(e.getMessage());
            return 2;
        }
    }
}
