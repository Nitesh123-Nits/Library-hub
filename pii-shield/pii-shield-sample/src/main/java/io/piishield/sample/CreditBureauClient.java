package io.piishield.sample;

import io.piishield.sample.LoanApplicationController.LoanApplicationResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Calls the pretend credit bureau in this same application over real HTTP. */
@Component
class CreditBureauClient {

    private static final Logger log = LoggerFactory.getLogger(CreditBureauClient.class);

    private final RestClient http;
    private final ServletWebServerApplicationContext server;

    CreditBureauClient(RestClient.Builder builder, ServletWebServerApplicationContext server) {
        this.http = builder.build();
        this.server = server;
    }

    void check(LoanApplicationResponse application) {
        log.info("Calling credit bureau for pan={}", application.pan());
        http.post().uri("http://localhost:{port}/partner/credit-bureau", server.getWebServer().getPort())
                .contentType(MediaType.APPLICATION_JSON).body(application).retrieve().toBodilessEntity();
    }
}
