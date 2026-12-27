package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.UnfinishedPolicy;
import io.libraryhub.idempotency.store.IdempotencyStore;
import io.libraryhub.idempotency.store.StoredResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;

/**
 * Holds back the response until its outcome is recorded.
 *
 * <p>Below 500 is a definite answer and is stored, including business rejections. A 5xx, or an exception nobody
 * handled, leaves the outcome unknown.
 */
public class IdempotencyFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);
    private static final int MAX_CACHED_REQUEST_BYTES = 10 * 1024 * 1024;

    private final IdempotencyStore store;
    private final String headerName;

    public IdempotencyFilter(IdempotencyStore store, String headerName) {
        this.store = store;
        this.headerName = headerName;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getHeader(headerName) == null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ContentCachingRequestWrapper cachedRequest = new ContentCachingRequestWrapper(request, MAX_CACHED_REQUEST_BYTES);
        ContentCachingResponseWrapper cachedResponse = new ContentCachingResponseWrapper(response);
        boolean returned = false;
        try {
            chain.doFilter(cachedRequest, cachedResponse);
            returned = true;
        } finally {
            if (cachedRequest.getAttribute(Attempt.REQUEST_ATTRIBUTE) instanceof Attempt attempt) {
                record(attempt, returned && cachedResponse.getStatus() < 500 ? cachedResponse : null);
            }
        }
        cachedResponse.copyBodyToResponse();
    }

    /** Never throws: the work is done, so the client must get its answer. An unrecorded key turns "unknown" later. */
    private void record(Attempt attempt, ContentCachingResponseWrapper definite) {
        try {
            boolean recorded;
            if (definite != null) {
                recorded = store.complete(attempt.recordId(), attempt.owner(), new StoredResponse(definite.getStatus(),
                        definite.getContentType(), definite.getHeader(HttpHeaders.LOCATION), definite.getContentAsByteArray()));
            } else if (attempt.policy() == UnfinishedPolicy.RERUN) {
                recorded = store.release(attempt.recordId(), attempt.owner());
            } else {
                recorded = store.interrupt(attempt.recordId(), attempt.owner());
                log.warn("Outcome unknown for {}: idempotency record {} needs checking", attempt.operation(), attempt.recordId());
            }
            if (!recorded) {
                log.error("{} ran longer than idempotency.lease and lost its key; idempotency record {}",
                        attempt.operation(), attempt.recordId());
            }
        } catch (RuntimeException e) {
            log.error("Could not record the outcome of {}; idempotency record {} will be treated as unknown",
                    attempt.operation(), attempt.recordId(), e);
        }
    }
}
