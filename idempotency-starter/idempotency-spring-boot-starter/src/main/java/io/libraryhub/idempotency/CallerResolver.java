package io.libraryhub.idempotency;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Tells whose key this is, so that one customer can never receive another customer's stored response.
 * The default is the authenticated principal. Declare a bean to use something else, such as a customer ID
 * header that your gateway sets and clients cannot forge.
 */
@FunctionalInterface
public interface CallerResolver {

    /** @return a stable ID; null or blank rejects the request */
    String resolve(HttpServletRequest request);
}
