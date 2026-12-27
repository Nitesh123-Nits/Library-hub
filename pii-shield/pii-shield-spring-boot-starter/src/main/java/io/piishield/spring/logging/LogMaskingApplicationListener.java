package io.piishield.spring.logging;

import ch.qos.logback.classic.LoggerContext;
import io.piishield.spring.PiiShieldProperties;
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.event.SpringApplicationEvent;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.ClassUtils;

import java.util.Set;

/**
 * Installs log masking as soon as Spring Boot has set up logging, long before beans exist, so startup logs are
 * covered too. Runs again when the application is ready, in case something reconfigured logging in between.
 */
public class LogMaskingApplicationListener implements ApplicationListener<SpringApplicationEvent>, Ordered {

    private static final boolean LOGBACK_PRESENT = ClassUtils.isPresent(
            "ch.qos.logback.classic.LoggerContext", LogMaskingApplicationListener.class.getClassLoader());

    @Override
    public void onApplicationEvent(SpringApplicationEvent event) {
        if (event instanceof ApplicationEnvironmentPreparedEvent prepared) {
            install(prepared.getEnvironment());
        } else if (event instanceof ApplicationReadyEvent ready) {
            install(ready.getApplicationContext().getEnvironment());
        }
    }

    private static void install(ConfigurableEnvironment environment) {
        PiiShieldProperties properties = Binder.get(environment).bindOrCreate("pii-shield", PiiShieldProperties.class);
        if (!properties.enabled() || !properties.logging().enabled()) {
            return;
        }
        if (!LOGBACK_PRESENT) {
            reportUncovered("Logback is not on the classpath", properties);
            return;
        }
        LogbackInstallation.run(properties);
    }

    private static void reportUncovered(String detail, PiiShieldProperties properties) {
        String message = "PII Shield is NOT masking some log output: " + detail;
        if (properties.logging().failOnUncoveredAppender()) {
            throw new IllegalStateException(message);
        }
        logger().warn(message);
    }

    private static Logger logger() {
        return LoggerFactory.getLogger(LogMaskingApplicationListener.class);
    }

    /** Right after Spring Boot's own logging set-up. */
    @Override
    public int getOrder() {
        return LoggingApplicationListener.DEFAULT_ORDER + 1;
    }

    /** Kept apart so that Logback classes load only when Logback is present. */
    private static final class LogbackInstallation {

        static void run(PiiShieldProperties properties) {
            ILoggerFactory factory = LoggerFactory.getILoggerFactory();
            if (!(factory instanceof LoggerContext context)) {
                reportUncovered("the active SLF4J provider is " + factory.getClass().getName(), properties);
                return;
            }
            Set<String> uncovered = LogMaskingInstaller.install(context, properties.toMasker());
            if (!uncovered.isEmpty()) {
                reportUncovered("unsupported appenders " + uncovered, properties);
            }
        }
    }
}
