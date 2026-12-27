package io.libraryhub.transactionguard;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.web.reactive.function.client.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.web.reactive.function.client.WebClient;

/** Every WebClient made with Spring Boot's builder. The filter runs on the thread that subscribes, or calls block(). */
@AutoConfiguration
@ConditionalOnClass(WebClient.class)
public class WebClientGuardAutoConfiguration {

    @Bean
    WebClientCustomizer transactionGuardWebClientCustomizer(ObjectProvider<TransactionGuard> guard) {
        return builder -> builder.filter((request, next) -> {
            guard.getObject().checkHttp(request.method().name(), request.url());
            return next.exchange(request);
        });
    }
}
