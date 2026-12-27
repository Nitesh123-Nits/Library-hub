package io.libraryhub.idempotency;

import io.libraryhub.idempotency.store.CompletedRecordCleaner;
import io.libraryhub.idempotency.store.IdempotencyStore;
import io.libraryhub.idempotency.store.JdbcIdempotencyStore;
import io.libraryhub.idempotency.web.IdempotencyErrorWriter;
import io.libraryhub.idempotency.web.IdempotencyFilter;
import io.libraryhub.idempotency.web.IdempotentInterceptor;
import io.libraryhub.idempotency.web.IdempotentMethodVerifier;
import io.libraryhub.idempotency.web.ProblemJsonErrorWriter;
import io.libraryhub.idempotency.web.ReplayAndErrorResolver;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;

import javax.sql.DataSource;
import java.security.Principal;
import java.time.Clock;
import java.util.function.Supplier;

@AutoConfiguration(after = {DataSourceAutoConfiguration.class, AopAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(IdempotencyProperties.class)
public class IdempotencyAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    IdempotencyStore idempotencyStore(ObjectProvider<DataSource> dataSources, IdempotencyProperties properties,
                                      ObjectProvider<Clock> clock) {
        DataSource dataSource = dataSources.getIfUnique(); // the only one, or the @Primary one
        if (dataSource == null) {
            throw new IllegalStateException("The idempotency starter needs one DataSource (mark one @Primary), or your own IdempotencyStore bean");
        }
        return new JdbcIdempotencyStore(dataSource, properties.tableName(), clockOf(clock));
    }

    @Bean
    @ConditionalOnMissingBean
    CallerResolver idempotencyCallerResolver() {
        return request -> {
            Principal principal = request.getUserPrincipal();
            return principal == null ? null : principal.getName();
        };
    }

    @Bean
    @ConditionalOnMissingBean
    IdempotencyErrorWriter idempotencyErrorWriter() {
        return new ProblemJsonErrorWriter();
    }

    /**
     * Innermost, so method security runs first. The interceptor is created on first use: advisors are built very
     * early, and its dependencies must not be.
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static Advisor idempotentAdvisor(ObjectProvider<IdempotencyStore> store, ObjectProvider<CallerResolver> caller,
                                     ObjectProvider<IdempotencyProperties> properties, ObjectProvider<Clock> clock) {
        Supplier<IdempotentInterceptor.Dependencies> dependencies = () -> new IdempotentInterceptor.Dependencies(
                store.getObject(), caller.getObject(), properties.getObject(), clockOf(clock));
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(
                new AnnotationMatchingPointcut(null, Idempotent.class, true), new IdempotentInterceptor(dependencies));
        advisor.setOrder(Ordered.LOWEST_PRECEDENCE);
        return advisor;
    }

    /** Close to the servlet: after security, and inside filters that compress or log the response. */
    @Bean
    FilterRegistrationBean<IdempotencyFilter> idempotencyFilter(IdempotencyStore store, IdempotencyProperties properties) {
        FilterRegistrationBean<IdempotencyFilter> registration =
                new FilterRegistrationBean<>(new IdempotencyFilter(store, properties.headerName()));
        registration.setOrder(Ordered.LOWEST_PRECEDENCE - 10);
        return registration;
    }

    @Bean
    ReplayAndErrorResolver idempotencyReplayAndErrorResolver(IdempotencyErrorWriter errorWriter) {
        return new ReplayAndErrorResolver(errorWriter);
    }

    @Bean
    IdempotentMethodVerifier idempotentMethodVerifier(ListableBeanFactory beans) {
        return new IdempotentMethodVerifier(beans);
    }

    @Bean
    CompletedRecordCleaner idempotencyRecordCleaner(IdempotencyStore store, IdempotencyProperties properties, ObjectProvider<Clock> clock) {
        return new CompletedRecordCleaner(store, properties.retention(), properties.cleanupInterval(), clockOf(clock));
    }

    private static Clock clockOf(ObjectProvider<Clock> clock) {
        return clock.getIfUnique(Clock::systemUTC);
    }
}
