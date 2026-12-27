package io.piishield.sample;

import io.piishield.core.PiiMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Support for the page in static/index.html. */
@RestController
@RequestMapping("/playground")
class PlaygroundController {

    private static final Logger log = LoggerFactory.getLogger(PlaygroundController.class);

    private final ObjectProvider<PiiMasker> masker; // absent when pii-shield.enabled=false

    PlaygroundController(ObjectProvider<PiiMasker> masker) {
        this.masker = masker;
    }

    @GetMapping("/status")
    Map<String, Boolean> status() {
        return Map.of("shieldOn", masker.getIfAvailable() != null);
    }

    /** Masks text by calling the library directly, and logs the same text the careless way. */
    @PostMapping(path = "/mask", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    String mask(@RequestBody String text) {
        log.info("Someone typed: {}", text);
        PiiMasker available = masker.getIfAvailable();
        return available == null ? text : available.mask(text);
    }

    @GetMapping(path = "/logs", produces = MediaType.TEXT_PLAIN_VALUE)
    String logs() {
        return RecentLogAppender.recent();
    }

    @DeleteMapping("/logs")
    void clearLogs() {
        RecentLogAppender.clear();
    }
}
