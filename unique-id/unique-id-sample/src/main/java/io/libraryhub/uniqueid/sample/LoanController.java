package io.libraryhub.uniqueid.sample;

import io.libraryhub.uniqueid.IdGenerator;
import io.libraryhub.uniqueid.spring.UniqueIds;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** How a normal service uses the library: settings are in application.yml. */
@RestController
class LoanController {

    private final IdGenerator loanIds;
    private final IdGenerator bankReferences;
    /** Stands in for a database column with a unique constraint. */
    private final Set<String> savedReferences = ConcurrentHashMap.newKeySet();

    LoanController(UniqueIds ids) {
        this.loanIds = ids.generator("loan");
        this.bankReferences = ids.generator("bank-reference");
    }

    @PostMapping("/loans")
    Map<String, String> create() {
        // Only 12 digits, so a repeat is possible: keep trying until the "database" accepts one
        String bankReference = bankReferences.nextId(savedReferences::add);
        return Map.of("loanId", loanIds.nextId(), "bankReference", bankReference);
    }
}
