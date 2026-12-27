package io.libraryhub.transactionguard;

import feign.RequestInterceptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

import java.net.URI;

/** Spring Cloud OpenFeign gives every client the RequestInterceptor beans it finds. */
@AutoConfiguration
@ConditionalOnClass(RequestInterceptor.class)
public class FeignGuardAutoConfiguration {

    @Bean
    RequestInterceptor transactionGuardFeignInterceptor(ObjectProvider<TransactionGuard> guard) {
        return request -> guard.getObject().checkHttp(request.method(), URI.create(request.feignTarget().url()));
    }
}
