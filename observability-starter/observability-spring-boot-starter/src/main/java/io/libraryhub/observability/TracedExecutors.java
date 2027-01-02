package io.libraryhub.observability;

import io.micrometer.context.ContextSnapshotFactory;
import org.springframework.beans.DirectFieldAccessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Carries the trace into @Async methods, for every executor bean and next to a decorator that the service already has.
 * Only the trace: other thread data, such as the logged-in user, is not passed on behind the service's back.
 */
class TracedExecutors implements BeanPostProcessor {

    private static final String FIELD = "taskDecorator"; // has no getter

    private final TaskDecorator carryTrace = new ContextPropagatingTaskDecorator(ContextSnapshotFactory.builder()
            .captureKeyPredicate(key -> key instanceof String name && name.startsWith("micrometer.")).build());

    @Override
    public Object postProcessBeforeInitialization(Object bean, String name) {
        if (bean instanceof ThreadPoolTaskExecutor executor) {
            executor.setTaskDecorator(withTrace(executor));
        } else if (bean instanceof SimpleAsyncTaskExecutor executor) { // used with virtual threads
            executor.setTaskDecorator(withTrace(executor));
        }
        return bean;
    }

    private TaskDecorator withTrace(Object executor) {
        TaskDecorator existing = (TaskDecorator) new DirectFieldAccessor(executor).getPropertyValue(FIELD);
        return existing == null ? carryTrace : task -> carryTrace.decorate(existing.decorate(task));
    }
}
