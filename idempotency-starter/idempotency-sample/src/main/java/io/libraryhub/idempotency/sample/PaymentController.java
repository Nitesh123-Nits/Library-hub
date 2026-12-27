package io.libraryhub.idempotency.sample;

import io.libraryhub.idempotency.Idempotent;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

@RestController
@RequestMapping("/payments")
class PaymentController {

    private final AtomicLong sequence = new AtomicLong();

    @Idempotent
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PaymentResponse pay(@RequestBody PaymentRequest request) {
        return new PaymentResponse("PAY-" + sequence.incrementAndGet(), request.amount(), "PENDING");
    }

    record PaymentRequest(String loanId, BigDecimal amount) {
    }

    record PaymentResponse(String paymentId, BigDecimal amount, String status) {
    }
}
