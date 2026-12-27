package io.libraryhub.audit.sample;

import io.libraryhub.audit.Actor;
import io.libraryhub.audit.ActorResolver;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@SpringBootApplication
public class SampleApplication {

    public static void main(String[] args) {
        SpringApplication.run(SampleApplication.class, args);
    }

    /** Demo only. In production read the authenticated user from the security context. */
    @Bean
    ActorResolver actorResolver() {
        return () -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                String user = attributes.getRequest().getHeader("X-Ops-User");
                return user == null ? null : Actor.operationsUser(user);
            }
            return null;
        };
    }
}
