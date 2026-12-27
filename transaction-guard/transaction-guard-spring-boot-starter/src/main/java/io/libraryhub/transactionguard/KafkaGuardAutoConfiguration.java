package io.libraryhub.transactionguard;

import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/** Kafka producers from factory beans. Transactional ones are left alone: Spring commits them after the database. */
@AutoConfiguration
@ConditionalOnClass(DefaultKafkaProducerFactory.class)
public class KafkaGuardAutoConfiguration {

    @Bean
    static BeanPostProcessor transactionGuardKafkaProducers(ObjectProvider<TransactionGuard> guard) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DefaultKafkaProducerFactory<?, ?> factory && !factory.transactionCapable()) {
                    guardProducersOf(factory, guard);
                }
                return bean;
            }
        };
    }

    private static <K, V> void guardProducersOf(DefaultKafkaProducerFactory<K, V> factory, ObjectProvider<TransactionGuard> guard) {
        factory.addPostProcessor(producer -> guarded(producer, guard));
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Producer<K, V> guarded(Producer<K, V> producer, ObjectProvider<TransactionGuard> guard) {
        return (Producer<K, V>) Proxy.newProxyInstance(Producer.class.getClassLoader(), new Class<?>[]{Producer.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("send")) {
                guard.getObject().checkMessage("Kafka send to " + ((ProducerRecord<?, ?>) arguments[0]).topic());
            }
            try {
                return method.invoke(producer, arguments);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }
}
