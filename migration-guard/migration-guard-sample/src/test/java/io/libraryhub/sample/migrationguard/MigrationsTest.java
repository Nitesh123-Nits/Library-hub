package io.libraryhub.sample.migrationguard;

import io.libraryhub.migrationguard.MigrationGuard;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

/** All that a service needs. The folder would normally be src/main/resources/db/migration. */
class MigrationsTest {

    @Test
    void migrationsAreSafeToDeploy() {
        new MigrationGuard().check(Path.of("src/test/resources/db/migration"));
    }
}
