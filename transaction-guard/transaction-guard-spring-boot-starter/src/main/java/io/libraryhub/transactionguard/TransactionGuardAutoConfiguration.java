package io.libraryhub.transactionguard;

import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.ComposablePointcut;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.reflect.Method;

/** The guard itself. Each kind of client has a configuration of its own, active only when that client is present. */
@AutoConfiguration
@EnableConfigurationProperties(TransactionGuardProperties.class)
public class TransactionGuardAutoConfiguration {

    @Bean
    TransactionGuard transactionGuard(TransactionGuardProperties properties, ObjectProvider<ViolationListener> listeners) {
        return new TransactionGuard(properties, listeners.orderedStream().toList());
    }

    @Bean
    static TransactionManagerTracking transactionGuardTracking() {
        return new TransactionManagerTracking();
    }

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static Advisor remoteCallAdvisor(ObjectProvider<TransactionGuard> guard) {
        MethodInterceptor check = invocation -> {
            Method method = AopUtils.getMostSpecificMethod(invocation.getMethod(), AopUtils.getTargetClass(invocation.getThis()));
            RemoteCall remoteCall = AnnotatedElementUtils.findMergedAnnotation(method, RemoteCall.class);
            if (remoteCall == null) {
                remoteCall = AnnotatedElementUtils.findMergedAnnotation(method.getDeclaringClass(), RemoteCall.class);
            }
            guard.getObject().check(remoteCall == null || remoteCall.value().isEmpty()
                    ? method.getDeclaringClass().getSimpleName() + "." + method.getName() : remoteCall.value());
            return invocation.proceed();
        };
        ComposablePointcut annotated = new ComposablePointcut(new AnnotationMatchingPointcut(RemoteCall.class, true))
                .union(new AnnotationMatchingPointcut(null, RemoteCall.class, true));
        return new DefaultPointcutAdvisor(annotated, check);
    }
}
