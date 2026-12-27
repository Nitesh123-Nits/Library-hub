package io.libraryhub.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.time.Clock;

@AutoConfiguration(after = {DataSourceTransactionManagerAutoConfiguration.class, JacksonAutoConfiguration.class, KafkaAutoConfiguration.class},
        afterName = "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration")
@EnableConfigurationProperties(OutboxProperties.class)
public class OutboxAutoConfiguration {

    @Bean
    OutboxStore outboxStore(DataSource dataSource, PlatformTransactionManager transactionManager) {
        return new OutboxStore(dataSource, transactionManager);
    }

    @Bean
    @ConditionalOnMissingBean(Outbox.class)
    JdbcOutbox outbox(DataSource dataSource, OutboxStore store, ObjectMapper mapper, OutboxProperties properties, ObjectProvider<Clock> clock) {
        return new JdbcOutbox(dataSource, store, mapper, properties.maxPayloadBytes(), clockOf(clock));
    }

    @Bean
    JdbcInbox inbox(DataSource dataSource, PlatformTransactionManager transactionManager, ObjectProvider<Clock> clock) {
        return new JdbcInbox(dataSource, transactionManager, clockOf(clock));
    }

    @Bean
    RetentionCleaner outboxRetentionCleaner(OutboxStore store, JdbcInbox inbox, OutboxProperties properties, ObjectProvider<Clock> clock) {
        return new RetentionCleaner(store, inbox, properties, clockOf(clock));
    }

    private static Clock clockOf(ObjectProvider<Clock> clock) {
        return clock.getIfUnique(Clock::systemUTC);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "outbox", name = "relay-enabled", matchIfMissing = true)
    static class RelayConfiguration {

        @Bean
        KafkaOutboxSender outboxSender(ProducerFactory<?, ?> producerFactory, OutboxProperties properties, ObjectMapper mapper) {
            return new KafkaOutboxSender(producerFactory.getConfigurationProperties(), properties.sendTimeout(), mapper);
        }

        @Bean
        OutboxRelay outboxRelay(OutboxStore store, KafkaOutboxSender sender, OutboxProperties properties, ObjectProvider<Clock> clock) {
            return new OutboxRelay(store, sender, properties, clockOf(clock));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    static class MetricsConfiguration {

        /** The one number to alert on: it rises when Kafka is down, an event is stuck, or no relay runs. */
        @Bean
        MeterBinder outboxMetrics(OutboxStore store, ObjectProvider<Clock> clock) {
            Clock now = clockOf(clock);
            return registry -> Gauge.builder("outbox.oldest.unpublished.age", store, source -> {
                Long oldest = source.oldestUnpublished();
                return oldest == null ? 0 : Math.max(0, now.millis() - oldest) / 1000.0;
            }).baseUnit("seconds").description("Age of the oldest event not yet sent to Kafka").register(registry);
        }
    }
}
