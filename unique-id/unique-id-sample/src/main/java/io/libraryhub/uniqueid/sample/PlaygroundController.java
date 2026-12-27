package io.libraryhub.uniqueid.sample;

import io.libraryhub.uniqueid.Alphabet;
import io.libraryhub.uniqueid.IdGenerator;
import io.libraryhub.uniqueid.IdStrategy;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Stream;

/** Lets the page in static/index.html try any settings. */
@RestController
class PlaygroundController {

    @PostMapping("/playground/ids")
    Result generate(@RequestBody Settings settings) {
        IdGenerator ids = IdGenerator.builder().strategy(settings.strategy()).prefix(settings.prefix())
                .alphabet(Alphabet.of(settings.characters())).length(settings.minLength(), settings.maxLength())
                .expectedIds(settings.expectedIds()).checkedByDatabase(settings.checkedByDatabase()).nodeId(1).build();
        return new Result(ids.length(), Stream.generate(ids::nextId).limit(10).toList());
    }

    @ExceptionHandler
    ProblemDetail refused(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    record Settings(IdStrategy strategy, String prefix, String characters, int minLength, int maxLength, long expectedIds,
                    boolean checkedByDatabase) {
    }

    record Result(int length, List<String> ids) {
    }
}
