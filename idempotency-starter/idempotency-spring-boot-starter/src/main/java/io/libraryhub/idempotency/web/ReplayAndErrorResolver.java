package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.IdempotencyException;
import io.libraryhub.idempotency.IdempotencyException.Code;
import io.libraryhub.idempotency.store.StoredResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Runs before the application's own handlers, whose catch-all could otherwise turn a replay into a 500. */
public class ReplayAndErrorResolver implements HandlerExceptionResolver, Ordered {

    static final String REPLAYED_HEADER = "Idempotency-Replayed";

    private final IdempotencyErrorWriter errorWriter;

    public ReplayAndErrorResolver(IdempotencyErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response, Object handler, Exception exception) {
        try {
            if (exception instanceof ReplaySignal replay) {
                replay(replay.response(), response);
            } else if (exception instanceof IdempotencyException error) {
                if (error.code() == Code.IDEMPOTENCY_IN_PROGRESS || error.code() == Code.IDEMPOTENCY_STORE_UNAVAILABLE) {
                    response.setHeader(HttpHeaders.RETRY_AFTER, "2");
                }
                errorWriter.write(error, request, response);
            } else {
                return null;
            }
            return new ModelAndView(); // handled
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void replay(StoredResponse stored, HttpServletResponse response) throws IOException {
        response.setHeader(REPLAYED_HEADER, "true");
        if (stored.location() != null) {
            response.setHeader(HttpHeaders.LOCATION, stored.location());
        }
        boolean hasBody = stored.body() != null && stored.body().length > 0;
        if (!hasBody && stored.status() >= 400) {
            response.sendError(stored.status()); // the original body came from the /error page, so it does again
            return;
        }
        response.setStatus(stored.status());
        if (stored.contentType() != null) {
            response.setContentType(stored.contentType());
        }
        if (hasBody) {
            response.getOutputStream().write(stored.body());
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
