package io.piishield.spring.web;

import io.piishield.core.PiiMasker;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** Exception messages often quote the input, so the text of RFC 9457 error responses is masked. */
@ControllerAdvice
public class ProblemDetailMaskingAdvice implements ResponseBodyAdvice<Object> {

    private final PiiMasker masker;

    public ProblemDetailMaskingAdvice(PiiMasker masker) {
        this.masker = masker;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true; // handlers may declare Object or ResponseEntity<?>, so the body itself decides
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ProblemDetail problem) {
            problem.setTitle(masker.mask(problem.getTitle()));
            problem.setDetail(masker.mask(problem.getDetail()));
        }
        return body;
    }
}
