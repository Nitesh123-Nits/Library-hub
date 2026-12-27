package io.piishield.spring.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.encoder.Encoder;
import ch.qos.logback.core.spi.AppenderAttachable;
import io.piishield.core.PiiMasker;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Set;
import java.util.TreeSet;

/** Wraps the encoder of every Logback appender that writes text. Safe to run more than once. */
final class LogMaskingInstaller {

    private LogMaskingInstaller() {
    }

    /** @return appenders that could not be covered, as "name (class)" */
    static Set<String> install(LoggerContext context, PiiMasker masker) {
        Set<String> uncovered = new TreeSet<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Logger logger : context.getLoggerList()) {
            installOn(logger.iteratorForAppenders(), masker, uncovered, visited);
        }
        return uncovered;
    }

    @SuppressWarnings("unchecked")
    private static void installOn(Iterator<Appender<ILoggingEvent>> appenders, PiiMasker masker,
                                  Set<String> uncovered, Set<Object> visited) {
        while (appenders.hasNext()) {
            Appender<ILoggingEvent> appender = appenders.next();
            if (!visited.add(appender)) {
                continue;
            }
            if (appender instanceof OutputStreamAppender<ILoggingEvent> output) {
                Encoder<ILoggingEvent> encoder = output.getEncoder();
                if (encoder != null && !(encoder instanceof MaskingEncoder)) {
                    MaskingEncoder masking = new MaskingEncoder(encoder, masker);
                    masking.setContext(output.getContext());
                    if (encoder.isStarted()) {
                        masking.start();
                    }
                    output.setEncoder(masking);
                }
            } else if (appender instanceof AppenderAttachable<?> parent) { // AsyncAppender
                installOn(((AppenderAttachable<ILoggingEvent>) parent).iteratorForAppenders(), masker, uncovered, visited);
            } else {
                uncovered.add(appender.getName() + " (" + appender.getClass().getName() + ")");
            }
        }
    }
}
