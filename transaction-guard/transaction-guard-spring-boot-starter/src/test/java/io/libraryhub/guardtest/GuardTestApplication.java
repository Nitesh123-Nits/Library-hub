package io.libraryhub.guardtest;

import com.sun.net.httpserver.HttpServer;
import io.libraryhub.transactionguard.RemoteCall;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;

/** A small application that makes the mistakes, and their correct versions, against a real HTTP server. */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import({GuardTestApplication.Outer.class, GuardTestApplication.Inner.class, GuardTestApplication.Storage.class})
class GuardTestApplication {

    record Paid(String id) {
    }

    @Bean
    DataSource dataSource() {
        return new DriverManagerDataSource("jdbc:h2:mem:guard;DB_CLOSE_DELAY=-1");
    }

    @Bean(destroyMethod = "")
    HttpServer partner() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        return server;
    }

    @Bean
    RestTemplate handMadeRestTemplate() {
        return new RestTemplate();
    }

    @Bean
    RestTemplate builtRestTemplate(RestTemplateBuilder builder) {
        return builder.build();
    }

    static class Outer {
        private final Inner inner;
        private final ApplicationEventPublisher events;

        Outer(Inner inner, ApplicationEventPublisher events) {
            this.inner = inner;
            this.events = events;
        }

        @Transactional
        public void inTransaction(Runnable work) {
            work.run();
        }

        public void withoutTransaction(Runnable work) {
            work.run();
        }

        @Transactional
        public void suspended(Runnable work) {
            inner.notSupported(work);
        }

        @Transactional
        public void nestedNew(Runnable work) {
            inner.requiresNew(work);
        }

        @Transactional
        public void payAndPublish() {
            events.publishEvent(new Paid("L-1"));
        }

        @Transactional
        public void fails() {
            throw new IllegalStateException("rolled back");
        }
    }

    static class Inner {
        private final HttpServer partner;
        private final RestClient http;

        Inner(HttpServer partner, RestClient.Builder builder) {
            this.partner = partner;
            this.http = builder.build();
        }

        void callPartner() {
            http.get().uri(url()).retrieve().toBodilessEntity();
        }

        String url() {
            return "http://localhost:" + partner.getAddress().getPort() + "/customers/ABCPE1234F?mobile=9876543210";
        }

        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        public void notSupported(Runnable work) {
            work.run();
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void requiresNew(Runnable work) {
            work.run();
        }

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        public void onPaid(Paid event) {
            callPartner();
        }
    }

    @RemoteCall("S3")
    static class Storage {
        public void upload() {
        }
    }
}
