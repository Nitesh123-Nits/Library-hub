package io.piishield.sample;

import io.piishield.core.PiiType;
import io.piishield.core.Sensitive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/loan-applications")
class LoanApplicationController {

    private static final Logger log = LoggerFactory.getLogger(LoanApplicationController.class);

    private final CreditBureauClient creditBureau;

    LoanApplicationController(CreditBureauClient creditBureau) {
        this.creditBureau = creditBureau;
    }

    @PostMapping
    LoanApplicationResponse apply(@RequestBody LoanApplicationRequest request) {
        log.info("Received {}", request); // a careless log line, on purpose
        if (request.amount() <= 0) {
            throw new IllegalArgumentException("Invalid amount for PAN " + request.pan());
        }
        LoanApplicationResponse response = new LoanApplicationResponse("APP-1", request.customerName(), request.pan(), request.mobile(),
                request.accountNumber(), request.amount());
        // The same object with @Sensitive fields goes to a partner, who must get the real values
        creditBureau.check(response);
        return response;
    }

    @ExceptionHandler
    ProblemDetail invalid(IllegalArgumentException e) {
        log.warn("Rejected", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    record LoanApplicationRequest(String customerName, String pan, String mobile, String accountNumber, long amount) {
    }

    record LoanApplicationResponse(
            String applicationId,
            @Sensitive(PiiType.NAME) String customerName,
            @Sensitive(PiiType.PAN) String pan,
            @Sensitive(PiiType.MOBILE) String mobile,
            @Sensitive(PiiType.ACCOUNT_NUMBER) String accountNumber,
            long amount) {
    }
}
