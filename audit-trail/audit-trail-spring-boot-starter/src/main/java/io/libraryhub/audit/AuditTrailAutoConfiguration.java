package io.libraryhub.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.time.Clock;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * After the transaction configuration on purpose: both advisors have the lowest order, and Spring then keeps them in
 * registration order. That puts auditing inside the transaction. If it ever were outside, the first call would fail.
 */
@AutoConfiguration(after = {DataSourceTransactionManagerAutoConfiguration.class, TransactionAutoConfiguration.class,
        JacksonAutoConfiguration.class, AopAutoConfiguration.class},
        afterName = "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration")
@EnableConfigurationProperties(AuditTrailProperties.class)
public class AuditTrailAutoConfiguration {

    @Bean
    ChainSigner auditChainSigner(AuditTrailProperties properties) {
        return new ChainSigner(properties.keys(), properties.activeKey());
    }

    @Bean
    ChangeDetector auditChangeDetector(ObjectMapper mapper, ChainSigner signer) {
        return new ChangeDetector(mapper, signer::fingerprint);
    }

    @Bean
    JdbcAuditTrail auditTrail(DataSource dataSource, PlatformTransactionManager transactionManager, ChainSigner signer,
                              ChangeDetector changeDetector, ObjectProvider<ActorResolver> actorResolver,
                              AuditTrailProperties properties, ObjectProvider<Clock> clock) {
        return new JdbcAuditTrail(dataSource, transactionManager, signer, changeDetector,
                actorResolver.getIfAvailable(() -> () -> null), properties.correlationIdKey(), clock.getIfUnique(Clock::systemUTC));
    }

    @Bean
    AuditVerifier auditVerifier(DataSource dataSource, PlatformTransactionManager transactionManager, ChainSigner signer) {
        return new AuditVerifier(dataSource, transactionManager, signer);
    }

    /** Dependencies are looked up on first use: advisors are built very early, and those beans must not be. */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static Advisor auditedAdvisor(ObjectProvider<JdbcAuditTrail> trail, ObjectProvider<ChangeDetector> changeDetector,
                                  ObjectProvider<AuditSource> sources) {
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(new AnnotationMatchingPointcut(null, Audited.class, true),
                new AuditedInterceptor(() -> new AuditedInterceptor.Dependencies(trail.getObject(), changeDetector.getObject(), byType(sources))));
        advisor.setOrder(Ordered.LOWEST_PRECEDENCE);
        return advisor;
    }

    @Bean
    AuditedMethodVerifier auditedMethodVerifier(ConfigurableListableBeanFactory beans, ObjectProvider<AuditSource> sources) {
        return new AuditedMethodVerifier(beans, byType(sources).keySet());
    }

    /** Two sources for one type are a mistake, and toMap refuses them. */
    private static Map<String, AuditSource> byType(ObjectProvider<AuditSource> sources) {
        return sources.stream().collect(Collectors.toMap(AuditSource::entityType, Function.identity()));
    }
}
