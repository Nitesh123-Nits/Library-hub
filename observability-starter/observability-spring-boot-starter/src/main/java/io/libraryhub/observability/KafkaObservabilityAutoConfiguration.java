package io.libraryhub.observability;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/** Spring Boot's properties only reach the Kafka beans that it creates itself. Many services declare their own. */
@AutoConfiguration
@ConditionalOnClass(KafkaTemplate.class)
@ConditionalOnProperty(name = "observability.enabled", matchIfMissing = true)
public class KafkaObservabilityAutoConfiguration {

    @Bean
    static BeanPostProcessor tracedKafkaBeans(Environment environment) {
        boolean sending = environment.getProperty("spring.kafka.template.observation-enabled", Boolean.class, true);
        boolean receiving = environment.getProperty("spring.kafka.listener.observation-enabled", Boolean.class, true);
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String name) {
                if (sending && bean instanceof KafkaTemplate<?, ?> template) {
                    template.setObservationEnabled(true);
                } else if (receiving && bean instanceof AbstractKafkaListenerContainerFactory<?, ?, ?> factory) {
                    factory.getContainerProperties().setObservationEnabled(true);
                }
                return bean;
            }
        };
    }
}
