package io.libraryhub.sample.observability.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

@Configuration
class ClientConfig {

    /** Normally loses the trace, because Spring Boot's RestTemplateBuilder is not used. The library connects it. */
    @Bean
    RestTemplate restTemplate() {
        return new RestTemplate();
    }
}
