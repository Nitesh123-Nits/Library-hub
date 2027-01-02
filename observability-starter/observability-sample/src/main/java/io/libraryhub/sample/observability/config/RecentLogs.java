package io.libraryhub.sample.observability.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Keeps the last log lines, so that the page can search them as Grafana would. Only for this demo. */
@Component
public class RecentLogs extends AppenderBase<ILoggingEvent> {

    private static final int LIMIT = 1_000;

    private final Deque<Line> lines = new ArrayDeque<>();

    public record Line(long time, String level, String thread, String logger, String message, String traceId) {
    }

    @PostConstruct
    void attach() {
        setContext(root().getLoggerContext());
        start();
        root().addAppender(this);
    }

    @PreDestroy
    void detach() {
        root().detachAppender(this);
    }

    public List<Line> of(String traceId) {
        synchronized (lines) {
            return lines.stream().filter(line -> traceId.equals(line.traceId())).toList();
        }
    }

    @Override
    protected void append(ILoggingEvent event) {
        String logger = event.getLoggerName().substring(event.getLoggerName().lastIndexOf('.') + 1);
        Line line = new Line(event.getTimeStamp(), event.getLevel().toString(), event.getThreadName(), logger,
                event.getFormattedMessage(), event.getMDCPropertyMap().get("traceId"));
        synchronized (lines) {
            lines.add(line);
            if (lines.size() > LIMIT) {
                lines.remove();
            }
        }
    }

    private static Logger root() {
        return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    }
}
