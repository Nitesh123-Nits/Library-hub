package io.libraryhub.sample.observability.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    /** Runs on another thread, where the trace is normally lost. */
    @Async
    public void sendConfirmation(long orderId) {
        log.info("Confirmation for order {} sent in the background", orderId);
    }
}
