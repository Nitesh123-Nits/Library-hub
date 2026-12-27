package io.libraryhub.transactionguard;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.boot.web.client.RestTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestTemplate;

/** RestTemplate beans, and every RestTemplate or RestClient made with Spring Boot's builders. */
@AutoConfiguration
@ConditionalOnClass(RestTemplate.class)
public class HttpClientGuardAutoConfiguration {

    @Bean
    RestTemplateCustomizer transactionGuardRestTemplateCustomizer(ObjectProvider<TransactionGuard> guard) {
        return restTemplate -> addTo(restTemplate, guard);
    }

    @Bean
    RestClientCustomizer transactionGuardRestClientCustomizer(ObjectProvider<TransactionGuard> guard) {
        return builder -> builder.requestInitializer(new HttpRequestCheck(guard::getObject));
    }

    @Bean
    static BeanPostProcessor transactionGuardRestTemplateBeans(ObjectProvider<TransactionGuard> guard) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof RestTemplate restTemplate) {
                    addTo(restTemplate, guard);
                }
                return bean;
            }
        };
    }

    private static void addTo(RestTemplate restTemplate, ObjectProvider<TransactionGuard> guard) {
        if (restTemplate.getClientHttpRequestInitializers().stream().noneMatch(HttpRequestCheck.class::isInstance)) {
            restTemplate.getClientHttpRequestInitializers().add(new HttpRequestCheck(guard::getObject));
        }
    }
}
