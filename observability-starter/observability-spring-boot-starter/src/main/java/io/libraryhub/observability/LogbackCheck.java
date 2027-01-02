package io.libraryhub.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.spi.AppenderAttachable;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Many services have their own Logback file, whose pattern knows nothing of traces. This formats one line with each
 * appender, without writing it, and looks whether the trace ID is in it. So it works for any pattern and for JSON.
 */
final class LogbackCheck {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN_ID = "00f067aa0ba902b7";

    private LogbackCheck() {
    }

    static List<String> appendersWithoutTraceId() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        check(context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME), names);
        return names;
    }

    private static void check(AppenderAttachable<ILoggingEvent> parent, List<String> names) {
        for (Iterator<Appender<ILoggingEvent>> appenders = parent.iteratorForAppenders(); appenders.hasNext(); ) {
            Appender<ILoggingEvent> appender = appenders.next();
            if (appender instanceof OutputStreamAppender<ILoggingEvent> writer && writer.getEncoder() != null) {
                byte[] line = writer.getEncoder().encode(event());
                if (line != null && !new String(line, StandardCharsets.UTF_8).contains(TRACE_ID)) {
                    names.add(appender.getName());
                }
            } else if (appender instanceof AppenderAttachable<?>) { // such as AsyncAppender
                @SuppressWarnings("unchecked")
                AppenderAttachable<ILoggingEvent> nested = (AppenderAttachable<ILoggingEvent>) appender;
                check(nested, names);
            }
        }
    }

    private static ILoggingEvent event() {
        Logger logger = (Logger) LoggerFactory.getLogger(LogbackCheck.class);
        LoggingEvent event = new LoggingEvent(LogbackCheck.class.getName(), logger, Level.INFO, "check", null, null);
        event.setMDCPropertyMap(Map.of("traceId", TRACE_ID, "spanId", SPAN_ID));
        return event;
    }
}
