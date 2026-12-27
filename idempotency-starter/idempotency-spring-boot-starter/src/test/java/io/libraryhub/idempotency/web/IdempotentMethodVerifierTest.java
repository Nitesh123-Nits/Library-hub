package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.Idempotent;
import io.libraryhub.idempotency.store.IdempotencyStore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotentMethodVerifierTest {

    @Test
    void acceptsAnOrdinaryMethod() {
        start(Good.class).close();
    }

    @Test
    void refusesToStartWhenAMethodCannotBeProtected() {
        assertThatThrownBy(() -> start(Async.class)).hasStackTraceContaining("not asynchronous");
        assertThatThrownBy(() -> start(Private.class)).hasStackTraceContaining("must not be private or final");
        assertThatThrownBy(() -> start(Good.class, "--spring.aop.auto=false",
                "--spring.autoconfigure.exclude=" + TransactionAutoConfiguration.class.getName())) // it would create the proxy too
                .hasStackTraceContaining("spring.aop.auto");
    }

    private static ConfigurableApplicationContext start(Class<?> controller, String... arguments) {
        String[] all = Arrays.copyOf(arguments, arguments.length + 1);
        all[arguments.length] = "--server.port=0";
        return new SpringApplication(TestApp.class, controller).run(all);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class TestApp {

        @Bean
        IdempotencyStore store() {
            return (IdempotencyStore) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{IdempotencyStore.class},
                    (proxy, method, arguments) -> {
                        throw new UnsupportedOperationException();
                    });
        }
    }

    @RestController
    static class Good {
        @Idempotent
        @PostMapping("/x")
        String x() {
            return "";
        }
    }

    @RestController
    static class Async {
        @Idempotent
        @PostMapping("/x")
        ResponseEntity<CompletableFuture<String>> x() {
            return null;
        }
    }

    @RestController
    static class Private {
        @Idempotent
        @PostMapping("/x")
        private String x() {
            return "";
        }
    }
}
