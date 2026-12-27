package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.Idempotent;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.ResolvableType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.async.DeferredResult;
import org.springframework.web.context.request.async.WebAsyncTask;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Stops startup if an {@link Idempotent} method would silently run unprotected. */
public class IdempotentMethodVerifier implements SmartInitializingSingleton {

    private static final List<Class<?>> UNSUPPORTED_RESULTS = List.of(Callable.class, DeferredResult.class, WebAsyncTask.class,
            CompletionStage.class, ResponseBodyEmitter.class, StreamingResponseBody.class, Flow.Publisher.class);

    private final ListableBeanFactory beans;

    public IdempotentMethodVerifier(ListableBeanFactory beans) {
        this.beans = beans;
    }

    @Override
    public void afterSingletonsInstantiated() {
        beans.getBeansOfType(RequestMappingHandlerMapping.class).values().stream()
                .flatMap(mapping -> mapping.getHandlerMethods().values().stream())
                .filter(method -> method.hasMethodAnnotation(Idempotent.class))
                .forEach(this::verify);
    }

    private void verify(HandlerMethod method) {
        Object bean = method.getBean() instanceof String name ? beans.getBean(name) : method.getBean();
        int modifiers = method.getMethod().getModifiers();
        boolean intercepted = bean instanceof Advised advised && Arrays.stream(advised.getAdvisors())
                .map(Advisor::getAdvice).anyMatch(IdempotentInterceptor.class::isInstance);
        if (!intercepted || Modifier.isPrivate(modifiers) || Modifier.isFinal(modifiers)) {
            throw new IllegalStateException("@Idempotent has no effect on " + method
                    + ": the method must not be private or final, and Spring must proxy the controller (check spring.aop.auto)");
        }
        ResolvableType result = ResolvableType.forMethodReturnType(method.getMethod());
        if (ResponseEntity.class.isAssignableFrom(result.toClass())) {
            result = result.as(ResponseEntity.class).getGeneric();
        }
        Class<?> type = result.toClass();
        if (UNSUPPORTED_RESULTS.stream().anyMatch(unsupported -> unsupported.isAssignableFrom(type))
                || type.getName().startsWith("reactor.")) {
            throw new IllegalStateException("@Idempotent supports only ordinary return values, not asynchronous or streamed ones: " + method);
        }
    }
}
