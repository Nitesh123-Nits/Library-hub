package io.libraryhub.idempotency.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.libraryhub.idempotency.IdempotencyException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

public class ProblemJsonErrorWriter implements IdempotencyErrorWriter {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public void write(IdempotencyException error, HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", "Request not processed");
        problem.put("status", error.code().status());
        problem.put("detail", error.getMessage());
        problem.put("code", error.code().name());
        response.setStatus(error.code().status());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(JSON.writeValueAsBytes(problem));
    }
}
