package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.CallerResolver;
import io.libraryhub.idempotency.IdempotencyException;
import io.libraryhub.idempotency.IdempotencyException.Code;
import io.libraryhub.idempotency.IdempotencyProperties;
import io.libraryhub.idempotency.Idempotent;
import io.libraryhub.idempotency.UnfinishedPolicy;
import io.libraryhub.idempotency.store.IdempotencyRecord;
import io.libraryhub.idempotency.store.IdempotencyRecord.Status;
import io.libraryhub.idempotency.store.IdempotencyStore;
import jakarta.servlet.http.HttpServletRequest;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.function.SingletonSupplier;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.WebUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Decides whether an {@link Idempotent} controller method runs. It wraps the method itself, so invalid requests have
 * already been refused and method security has already passed: neither uses up a key or sees a stored response.
 */
public class IdempotentInterceptor implements MethodInterceptor {

    private static final int MAX_OPERATION_LENGTH = 200;

    public record Dependencies(IdempotencyStore store, CallerResolver callerResolver, IdempotencyProperties properties, Clock clock) {
    }

    private final Supplier<Dependencies> dependencies;

    /** @param dependencies resolved once, on the first request */
    public IdempotentInterceptor(Supplier<Dependencies> dependencies) {
        this.dependencies = SingletonSupplier.of(dependencies);
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Class<?> targetClass = invocation.getThis() == null ? null : AopUtils.getTargetClass(invocation.getThis());
        Idempotent idempotent = AnnotatedElementUtils.findMergedAnnotation(
                AopUtils.getMostSpecificMethod(invocation.getMethod(), targetClass), Idempotent.class);
        HttpServletRequest request = currentRequest();

        Attempt attempt = begin(request, idempotent);
        request.setAttribute(Attempt.REQUEST_ATTRIBUTE, attempt); // IdempotencyFilter records how it ended
        try {
            return invocation.proceed();
        } catch (Throwable thrown) {
            for (Class<? extends Throwable> type : idempotent.releaseOn()) {
                if (type.isInstance(thrown)) {
                    release(attempt, thrown);
                    request.removeAttribute(Attempt.REQUEST_ATTRIBUTE);
                    break;
                }
            }
            throw thrown;
        }
    }

    private void release(Attempt attempt, Throwable thrown) {
        try {
            dependencies.get().store().release(attempt.recordId(), attempt.owner());
        } catch (RuntimeException e) { // the key stays taken until its lease ends; the client still gets the real error
            thrown.addSuppressed(e);
        }
    }

    private Attempt begin(HttpServletRequest request, Idempotent idempotent) {
        IdempotencyProperties properties = dependencies.get().properties();
        String key = validKey(request.getHeader(properties.headerName()));
        ContentCachingRequestWrapper cached = WebUtils.getNativeRequest(request, ContentCachingRequestWrapper.class);
        if (cached == null) {
            throw new IllegalStateException("IdempotencyFilter did not run for " + request.getRequestURI());
        }
        String contentType = request.getContentType();
        if (contentType != null && contentType.startsWith("multipart/")) {
            throw new IllegalStateException("@Idempotent does not support multipart requests");
        }
        String caller = dependencies.get().callerResolver().resolve(request);
        if (caller == null || caller.isBlank()) {
            throw new IllegalStateException("@Idempotent needs to know the caller: authenticate the request or declare a CallerResolver bean");
        }

        String operation = operation(request, idempotent);
        String id = Hashing.sha256(Hashing.bytes(operation), Hashing.bytes(caller), Hashing.bytes(key));
        String requestHash = Hashing.sha256(Hashing.bytes(request.getMethod()), Hashing.bytes(request.getRequestURI()),
                Hashing.bytes(request.getQueryString()), Hashing.canonicalBody(cached.getContentAsByteArray(), contentType));
        String owner = UUID.randomUUID().toString();
        try {
            claim(IdempotencyRecord.started(id, operation, key, requestHash, owner,
                    dependencies.get().clock().instant().plus(properties.lease())), idempotent.onUnfinished());
        } catch (TransientDataAccessException | CannotGetJdbcConnectionException | CannotCreateTransactionException e) {
            throw new IdempotencyException(Code.IDEMPOTENCY_STORE_UNAVAILABLE, e);
        }
        return new Attempt(id, owner, operation, idempotent.onUnfinished());
    }

    /** Returns only if this request now holds the key. */
    private void claim(IdempotencyRecord wanted, UnfinishedPolicy policy) {
        IdempotencyStore store = dependencies.get().store();
        Optional<IdempotencyRecord> found = store.insertOrFind(wanted);
        if (found.isEmpty()) {
            return;
        }
        IdempotencyRecord existing = found.get();
        if (!existing.requestHash().equals(wanted.requestHash())) {
            throw new IdempotencyException(Code.IDEMPOTENCY_KEY_REUSED);
        }
        if (existing.status() == Status.COMPLETED) {
            throw new ReplaySignal(existing.response());
        }
        Instant now = dependencies.get().clock().instant();
        if (existing.status() == Status.IN_PROGRESS && existing.lockedUntil().isAfter(now)) {
            throw new IdempotencyException(Code.IDEMPOTENCY_IN_PROGRESS);
        }
        if (policy == UnfinishedPolicy.REJECT) {
            throw new IdempotencyException(Code.IDEMPOTENCY_OUTCOME_UNKNOWN);
        }
        if (!store.takeOver(existing, wanted.owner(), wanted.lockedUntil())) {
            throw new IdempotencyException(Code.IDEMPOTENCY_IN_PROGRESS); // another repeat was faster
        }
    }

    private static String validKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IdempotencyException(Code.IDEMPOTENCY_KEY_MISSING);
        }
        if (key.length() > 128 || !key.chars().allMatch(c -> c > 0x20 && c < 0x7F)) {
            throw new IdempotencyException(Code.IDEMPOTENCY_KEY_INVALID);
        }
        return key;
    }

    private static String operation(HttpServletRequest request, Idempotent idempotent) {
        String operation = idempotent.operation();
        if (operation.isEmpty()) {
            operation = request.getMethod() + " " + request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        }
        if (operation.length() > MAX_OPERATION_LENGTH) {
            throw new IllegalStateException("Set a shorter @Idempotent(operation = ...) for " + operation);
        }
        return operation;
    }

    private static HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        throw new IllegalStateException("@Idempotent methods can only be called through an HTTP request");
    }
}
