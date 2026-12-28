package io.libraryhub.sample.migrationguard;

import io.libraryhub.migrationguard.MigrationGuard;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Checks the text on the page. Nothing is executed. */
@RestController
class PlaygroundController {

    private final MigrationGuard guard = new MigrationGuard();

    @PostMapping(path = "/playground/check", consumes = MediaType.TEXT_PLAIN_VALUE)
    List<Result> check(@RequestBody(required = false) String sql) {
        return guard.findingsIn("your-script.sql", sql == null ? "" : sql).stream()
                .map(finding -> new Result(finding.line(), finding.rule().id(), finding.rule().kind().label(), finding.table(),
                        finding.rule().problem(), finding.rule().advice())).toList();
    }

    @ExceptionHandler
    ProblemDetail refused(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    record Result(int line, String rule, String kind, String table, String problem, String advice) {
    }
}
