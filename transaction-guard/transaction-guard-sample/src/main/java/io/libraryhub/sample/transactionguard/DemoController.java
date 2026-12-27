package io.libraryhub.sample.transactionguard;

import io.libraryhub.transactionguard.TransactionGuard;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

@RestController
class DemoController {

    private static final int CUSTOMERS = 20;

    private final LoanService loans;
    private final TransactionGuard guard;

    DemoController(LoanService loans, TransactionGuard guard) {
        this.loans = loans;
        this.guard = guard;
    }

    @PostMapping("/bank/transfer/{id}")
    void slowBank(@PathVariable long id) throws InterruptedException {
        Thread.sleep(300);
    }

    /** 20 customers at the same moment, with a pool of 5 connections. */
    @PostMapping("/demo/{way}")
    Result run(@PathVariable String way) {
        guard.clear();
        Runnable disburse = way.equals("inside") ? loans::disburseInsideTransaction : loans::disburseOutsideTransaction;
        ExecutorService customers = Executors.newFixedThreadPool(CUSTOMERS);
        try {
            long start = System.nanoTime();
            CompletableFuture.allOf(IntStream.range(0, CUSTOMERS).mapToObj(i -> CompletableFuture.runAsync(disburse, customers))
                    .toArray(CompletableFuture[]::new)).join();
            return new Result((System.nanoTime() - start) / 1_000_000, guard.violations().stream().map(Object::toString).toList());
        } finally {
            customers.shutdown();
        }
    }

    record Result(long millis, List<String> warnings) {
    }
}
