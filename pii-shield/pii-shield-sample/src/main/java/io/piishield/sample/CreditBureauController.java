package io.piishield.sample;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Stands in for a partner. Remembers the last raw request so that the page can show what a partner receives. */
@RestController
@RequestMapping("/partner/credit-bureau")
class CreditBureauController {

    private volatile String lastRequest = "";

    @PostMapping
    void check(@RequestBody String body) {
        lastRequest = body;
    }

    @GetMapping(produces = MediaType.TEXT_PLAIN_VALUE)
    String lastRequest() {
        return lastRequest;
    }
}
