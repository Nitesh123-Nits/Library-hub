package io.libraryhub.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;

/** Stops startup if an {@link Audited} method would silently go unrecorded. */
final class AuditedMethodVerifier implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(AuditedMethodVerifier.class);

    private final ConfigurableListableBeanFactory beans;
    private final Set<String> sourceTypes;

    AuditedMethodVerifier(ConfigurableListableBeanFactory beans, Set<String> sourceTypes) {
        this.beans = beans;
        this.sourceTypes = sourceTypes;
    }

    @Override
    public void afterSingletonsInstantiated() {
        for (String name : beans.getBeanDefinitionNames()) {
            Class<?> type = beans.getType(name, false);
            if (type == null || type.getName().startsWith("org.springframework.")) {
                continue;
            }
            Map<Method, Audited> methods = MethodIntrospector.selectMethods(ClassUtils.getUserClass(type),
                    (MethodIntrospector.MetadataLookup<Audited>) method -> AnnotatedElementUtils.findMergedAnnotation(method, Audited.class));
            methods.forEach((method, audited) -> verify(name, method, audited));
        }
    }

    private void verify(String beanName, Method method, Audited audited) {
        boolean intercepted = !beans.isSingleton(beanName) || beans.getSingleton(beanName) instanceof Advised advised
                && Arrays.stream(advised.getAdvisors()).map(Advisor::getAdvice).anyMatch(AuditedInterceptor.class::isInstance);
        if (!intercepted || Modifier.isPrivate(method.getModifiers()) || Modifier.isFinal(method.getModifiers())) {
            throw new IllegalStateException("@Audited has no effect on " + method
                    + ": the method must not be private or final, and Spring must proxy its bean (check spring.aop.auto)");
        }
        if (!sourceTypes.contains(audited.entityType())) {
            log.warn("No AuditSource bean for '{}': {} will be audited without before and after values", audited.entityType(), method);
        }
    }
}
