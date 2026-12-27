package io.piishield.spring;

import io.piishield.core.PatternDetector;
import io.piishield.core.PiiMasker;
import io.piishield.core.PiiType;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Settings under {@code pii-shield}.
 *
 * @param enabled          master switch for log and response masking
 * @param keys             extra field names to mask, per type
 * @param ignoredKeys      field names never treated as sensitive
 * @param disabledPatterns types not detected by shape; their field names still apply
 * @param customPatterns   extra shapes, such as an internal customer ID
 */
@ConfigurationProperties("pii-shield")
public record PiiShieldProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue Map<PiiType, Set<String>> keys,
        @DefaultValue Set<String> ignoredKeys,
        @DefaultValue Set<PiiType> disabledPatterns,
        @DefaultValue List<CustomPattern> customPatterns,
        @DefaultValue Logging logging,
        @DefaultValue Web web) {

    public record CustomPattern(PiiType type, String regex) {
    }

    /**
     * @param enabled                masks all log output
     * @param failOnUncoveredAppender stops startup if a log appender cannot be masked, instead of warning
     */
    public record Logging(@DefaultValue("true") boolean enabled, @DefaultValue("false") boolean failOnUncoveredAppender) {
    }

    /** @param enabled masks {@code @Sensitive} fields and ProblemDetail text in Spring MVC responses */
    public record Web(@DefaultValue("true") boolean enabled) {
    }

    public PiiMasker toMasker() {
        PiiMasker.Builder builder = PiiMasker.builder().ignoreKeys(ignoredKeys);
        keys.forEach(builder::keys);
        disabledPatterns.forEach(builder::disablePattern);
        customPatterns.forEach(custom -> builder.detector(new PatternDetector(custom.type(), custom.regex())));
        return builder.build();
    }
}
