package io.piishield.spring.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.AbstractJackson2HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Gives Spring MVC its own JSON converter with masking switched on.
 *
 * <p>The existing converter is replaced, never modified, because Boot shares the same instance with
 * RestTemplate and RestClient builders.
 */
public class ResponseMaskingConfigurer implements WebMvcConfigurer, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ResponseMaskingConfigurer.class);

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.replaceAll(converter -> {
            if (converter.getClass() == MappingJackson2HttpMessageConverter.class) {
                return maskingCopy((MappingJackson2HttpMessageConverter) converter);
            }
            if (converter instanceof AbstractJackson2HttpMessageConverter) {
                log.warn("PII Shield does not mask responses written by {}", converter.getClass().getName());
            }
            return converter;
        });
    }

    private static MappingJackson2HttpMessageConverter maskingCopy(MappingJackson2HttpMessageConverter original) {
        ObjectMapper mapper = original.getObjectMapper().copy();
        mapper.registerModule(new SensitiveJacksonModule());
        MappingJackson2HttpMessageConverter copy = new MappingJackson2HttpMessageConverter(mapper);
        copy.setSupportedMediaTypes(original.getSupportedMediaTypes());
        copy.setDefaultCharset(original.getDefaultCharset());
        return copy;
    }

    /** Last, so converters added by the service are covered as well. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
