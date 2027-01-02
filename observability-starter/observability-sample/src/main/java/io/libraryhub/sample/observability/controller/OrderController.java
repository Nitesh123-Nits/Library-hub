package io.libraryhub.sample.observability.controller;

import io.libraryhub.sample.observability.config.DemoProperties;
import io.libraryhub.sample.observability.config.RecentLogs;
import io.libraryhub.sample.observability.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;

@RestController
class OrderController {

    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    private final OrderService orders;
    private final RecentLogs logs;
    private final DemoProperties demo;

    OrderController(OrderService orders, RecentLogs logs, DemoProperties demo) {
        this.orders = orders;
        this.logs = logs;
        this.demo = demo;
    }

    /** @param payment what the payment service should do: ok, slow or fail */
    @PostMapping("/orders")
    Map<String, Object> order(@RequestParam(defaultValue = "ok") String payment) {
        log.info("Order received");
        return Map.of("orderId", orders.place(payment));
    }

    @GetMapping("/demo/logs/{traceId}")
    List<RecentLogs.Line> logs(@PathVariable String traceId) {
        return logs.of(traceId);
    }

    @GetMapping("/demo/info")
    DemoProperties info() {
        return demo;
    }

    @ExceptionHandler
    ProblemDetail paymentFailed(RestClientException e) {
        log.error("Order failed: {}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, "The payment service failed");
    }
}
