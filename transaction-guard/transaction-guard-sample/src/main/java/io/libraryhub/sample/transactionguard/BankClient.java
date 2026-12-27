package io.libraryhub.sample.transactionguard;

import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Calls the pretend bank in this same application over real HTTP. */
@Component
class BankClient {

    private final RestClient http;
    private final ServletWebServerApplicationContext server;

    BankClient(RestClient.Builder builder, ServletWebServerApplicationContext server) {
        this.http = builder.build();
        this.server = server;
    }

    void transfer(long loanId) {
        http.post().uri("http://localhost:{port}/bank/transfer/{id}", server.getWebServer().getPort(), loanId)
                .retrieve().toBodilessEntity();
    }
}
