package io.libraryhub.sample.observability.service;

import io.libraryhub.sample.observability.repository.DemoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final DemoRepository repository;

    PaymentService(DemoRepository repository) {
        this.repository = repository;
    }

    public void pay(long orderId, String behaviour) {
        log.info("Payment for order {} started", orderId);
        if (behaviour.equals("fail")) {
            log.error("The bank refused the connection");
            throw new IllegalStateException("The bank is not available");
        }
        if (behaviour.equals("slow")) {
            repository.slowQuery();
        }
        log.info("Payment for order {} done", orderId);
    }

    @KafkaListener(topics = "order-paid", autoStartup = "${demo.listen:${demo.kafka}}")
    void orderPaid(String orderId) {
        log.info("Event from Kafka: order {} is paid", orderId);
    }
}
