package io.libraryhub.audit;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.util.function.SingletonSupplier;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Takes a snapshot, runs the method, takes another, and records the difference: all in the method's transaction. */
final class AuditedInterceptor implements MethodInterceptor {

    record Dependencies(JdbcAuditTrail trail, ChangeDetector changeDetector, Map<String, AuditSource> sources) {
    }

    private final Supplier<Dependencies> dependencies;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final Map<String, Expression> expressions = new ConcurrentHashMap<>();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();

    AuditedInterceptor(Supplier<Dependencies> dependencies) {
        this.dependencies = SingletonSupplier.of(dependencies);
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Method method = AopUtils.getMostSpecificMethod(invocation.getMethod(), AopUtils.getTargetClass(invocation.getThis()));
        Audited audited = AnnotatedElementUtils.findMergedAnnotation(method, Audited.class);
        Dependencies use = dependencies.get();
        use.trail().requireTransaction();

        EvaluationContext context = new MethodBasedEvaluationContext(invocation.getThis(), method, invocation.getArguments(), parameterNames);
        AuditSource source = use.sources().get(audited.entityType());
        boolean idFromResult = audited.entityId().contains("#result");
        String entityId = idFromResult ? null : evaluate(audited.entityId(), context);
        // Arguments may be modified by the method, so read the reason first
        String reason = audited.reason().isEmpty() ? null : evaluate(audited.reason(), context);
        ObjectNode before = source == null || idFromResult ? null : use.changeDetector().freeze(source.snapshot(entityId));

        Object result = invocation.proceed();

        if (idFromResult) {
            context.setVariable("result", result);
            entityId = evaluate(audited.entityId(), context);
        }
        Object after = source == null ? null : source.snapshot(entityId);
        use.trail().record(new AuditEvent(audited.action(), audited.entityType(), entityId, reason, before, after));
        return result;
    }

    private String evaluate(String expression, EvaluationContext context) {
        Object value = expressions.computeIfAbsent(expression, parser::parseExpression).getValue(context);
        return value == null ? null : value.toString();
    }
}
