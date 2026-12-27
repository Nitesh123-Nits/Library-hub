package io.libraryhub.uniqueid.spring;

import io.libraryhub.uniqueid.IdGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.HashMap;
import java.util.Map;

/** Builds every generator at startup, so that an unsafe length is found then and not in production. */
@AutoConfiguration
@EnableConfigurationProperties(UniqueIdProperties.class)
public class UniqueIdAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(UniqueIdAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    UniqueIds uniqueIds(UniqueIdProperties properties) {
        Map<String, IdGenerator> generators = new HashMap<>();
        generators.put(UniqueIds.DEFAULT, IdGenerator.builder().build());
        properties.generators().forEach((name, settings) -> {
            try {
                IdGenerator generator = settings.create(properties.nodeId());
                generators.put(name, generator);
                log.info("ID generator '{}': {}, {} characters", name, settings.strategy(), generator.length());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("unique-id.generators." + name + ": " + e.getMessage(), e);
            }
        });
        return new UniqueIds(generators);
    }
}
