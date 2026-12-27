package io.libraryhub.transactionguard;

import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestInitializer;

import java.util.function.Supplier;

/** For RestTemplate and RestClient. An initializer, because an interceptor would make them buffer large uploads. */
final class HttpRequestCheck implements ClientHttpRequestInitializer {

    private final Supplier<TransactionGuard> guard;

    HttpRequestCheck(Supplier<TransactionGuard> guard) {
        this.guard = guard;
    }

    @Override
    public void initialize(ClientHttpRequest request) {
        guard.get().checkHttp(request.getMethod().name(), request.getURI());
    }
}
