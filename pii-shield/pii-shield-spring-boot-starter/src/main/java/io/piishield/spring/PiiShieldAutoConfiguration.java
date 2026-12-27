package io.piishield.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.piishield.core.PiiMasker;
import io.piishield.spring.web.ProblemDetailMaskingAdvice;
import io.piishield.spring.web.ResponseMaskingConfigurer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Log masking is not here: it must start before beans exist (see LogMaskingApplicationListener). */
@AutoConfiguration
@ConditionalOnProperty(prefix = "pii-shield", name = "enabled", matchIfMissing = true)
@EnableConfigurationProperties(PiiShieldProperties.class)
public class PiiShieldAutoConfiguration {

    /** For masking text by hand, e.g. before saving a partner's raw response. */
    @Bean
    @ConditionalOnMissingBean
    PiiMasker piiMasker(PiiShieldProperties properties) {
        return properties.toMasker();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass({WebMvcConfigurer.class, ObjectMapper.class})
    @ConditionalOnProperty(prefix = "pii-shield.web", name = "enabled", matchIfMissing = true)
    static class WebConfiguration {

        @Bean
        ResponseMaskingConfigurer piiShieldResponseMaskingConfigurer() {
            return new ResponseMaskingConfigurer();
        }

        @Bean
        ProblemDetailMaskingAdvice piiShieldProblemDetailMaskingAdvice(PiiMasker masker) {
            return new ProblemDetailMaskingAdvice(masker);
        }
    }
}
