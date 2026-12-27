package io.libraryhub.idempotency.web;

import io.libraryhub.idempotency.IdempotencyException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/** Declare a bean of this type to answer in your own error format. The default is RFC 9457 problem JSON. */
@FunctionalInterface
public interface IdempotencyErrorWriter {

    void write(IdempotencyException error, HttpServletRequest request, HttpServletResponse response) throws IOException;
}
