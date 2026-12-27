package io.libraryhub.idempotency.sample;

import io.libraryhub.idempotency.CallerResolver;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class SampleApplication {

    public static void main(String[] args) {
        SpringApplication.run(SampleApplication.class, args);
    }

    /** Demo only. In production use the authenticated user, or a header that only your gateway can set. */
    @Bean
    CallerResolver callerResolver() {
        return request -> request.getHeader("X-Customer-Id");
    }
}
