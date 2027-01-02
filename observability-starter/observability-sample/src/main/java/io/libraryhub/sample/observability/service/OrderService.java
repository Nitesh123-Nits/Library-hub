package io.libraryhub.sample.observability.service;

import io.libraryhub.sample.observability.config.DemoProperties;
import io.libraryhub.sample.observability.repository.DemoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final DemoRepository repository;
    private final RestTemplate http;
    private final NotificationService notifications;
    private final KafkaTemplate<String, String> kafka;
    private final DemoProperties demo;

    OrderService(DemoRepository repository, RestTemplate http, NotificationService notifications,
                 KafkaTemplate<String, String> kafka, DemoProperties demo) {
        this.repository = repository;
        this.http = http;
        this.notifications = notifications;
        this.kafka = kafka;
        this.demo = demo;
    }

    public long place(String paymentBehaviour) {
        long id = repository.insertOrder();
        log.info("Order {} saved, asking for the payment", id);
        http.postForLocation(demo.paymentUrl() + "/payments?orderId={id}&behaviour={behaviour}", null, id, paymentBehaviour);
        notifications.sendConfirmation(id);
        if (demo.kafka()) {
            kafka.send("order-paid", String.valueOf(id));
        }
        log.info("Order {} done", id);
        return id;
    }
}
