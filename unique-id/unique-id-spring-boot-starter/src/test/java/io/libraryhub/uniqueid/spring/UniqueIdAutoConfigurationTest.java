package io.libraryhub.uniqueid.spring;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UniqueIdAutoConfigurationTest {

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(UniqueIdAutoConfiguration.class));

    @Test
    void worksWithoutAnyConfiguration() {
        application.run(context -> assertThat(context.getBean(UniqueIds.class).next()).hasSize(16));
    }

    @Test
    void readsEverySetting() {
        application.withPropertyValues(
                "unique-id.node-id=5",
                "unique-id.generators.loan.prefix=LN", "unique-id.generators.loan.min-length=10", "unique-id.generators.loan.max-length=20",
                "unique-id.generators.bank-reference.alphabet=digits", "unique-id.generators.bank-reference.length=12",
                "unique-id.generators.bank-reference.expected-ids=1000",
                "unique-id.generators.coupon.custom-characters=ACEH", "unique-id.generators.coupon.checked-by-database=true",
                "unique-id.generators.event.strategy=time-ordered",
                "unique-id.generators.row.strategy=snowflake"
        ).run(context -> {
            UniqueIds ids = context.getBean(UniqueIds.class);
            assertThat(ids.next("loan")).hasSize(18).startsWith("LN");
            assertThat(ids.next("bank-reference")).matches("[0-9]{12}");
            assertThat(ids.next("coupon")).matches("[ACEH]+");
            assertThat(ids.next("event")).hasSize(20);
            assertThat(ids.next("row")).matches("[0-9]{19}");
            assertThat(ids.next()).hasSize(16);
            assertThatThrownBy(() -> ids.next("lone")).hasMessageContaining("'lone'").hasMessageContaining("loan");
        });
    }

    @Test
    void anUnsafeLengthStopsStartupAndNamesTheGenerator() {
        assertStartupFails("unique-id.generators.bank.alphabet=DIGITS", "unique-id.generators.bank.max-length=12", "unique-id.generators.bank: ", "at least 24");
        assertStartupFails("unique-id.generators.x.length=20", "unique-id.generators.x.max-length=30", "either length");
        assertStartupFails("unique-id.generators.x.strategy=SNOWFLAKE", "unique-id.generators.x.prefix=A", "nodeId");
    }

    private void assertStartupFails(String first, String second, String... messages) {
        application.withPropertyValues(first, second).run(context -> {
            assertThat(context.getStartupFailure()).isNotNull();
            for (String message : messages) {
                assertThat(context.getStartupFailure()).hasStackTraceContaining(message);
            }
        });
    }
}
