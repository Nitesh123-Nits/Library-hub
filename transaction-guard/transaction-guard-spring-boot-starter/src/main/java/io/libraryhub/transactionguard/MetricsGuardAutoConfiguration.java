package io.libraryhub.transactionguard;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/** Counts every violation, including those the log keeps quiet about. */
@AutoConfiguration
@ConditionalOnClass(MeterRegistry.class)
public class MetricsGuardAutoConfiguration {

    @Bean
    ViolationListener transactionGuardMetrics(ObjectProvider<MeterRegistry> registry) {
        return violation -> registry.ifAvailable(meters ->
                meters.counter("transaction.guard.violations", "transaction", violation.transaction()).increment());
    }
}
