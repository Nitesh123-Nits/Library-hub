package io.libraryhub.observability;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.DirectFieldAccessor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;

import java.util.function.BiFunction;

/** Connects an HTTP client to tracing if nobody did. Clients that are already connected are left alone. */
class ClientPostProcessor<T> implements BeanPostProcessor {

    private final Class<T> type;
    private final ObjectProvider<ObservationRegistry> registry;
    private final BiFunction<T, ObservationRegistry, T> connect;

    ClientPostProcessor(Class<T> type, ObjectProvider<ObservationRegistry> registry, BiFunction<T, ObservationRegistry, T> connect) {
        this.type = type;
        this.registry = registry;
        this.connect = connect;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String name) {
        if (!type.isInstance(bean) || !isUnconnected(bean)) {
            return bean;
        }
        ObservationRegistry observations = registry.getIfAvailable();
        return observations == null ? bean : connect.apply(type.cast(bean), observations);
    }

    /** The clients offer no common way to ask. Mocks and other implementations do not have the field, and are left alone. */
    private static boolean isUnconnected(Object client) {
        DirectFieldAccessor fields = new DirectFieldAccessor(client);
        return fields.isReadableProperty("observationRegistry")
                && fields.getPropertyValue("observationRegistry") instanceof ObservationRegistry current && current.isNoop();
    }
}
