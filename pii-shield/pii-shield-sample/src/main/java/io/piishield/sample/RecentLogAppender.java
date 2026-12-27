package io.piishield.sample;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Keeps the last log lines in memory for the page. An ordinary Logback appender that knows nothing about PII Shield,
 * so what it receives is exactly what a log file would contain.
 */
public class RecentLogAppender extends OutputStreamAppender<ILoggingEvent> {

    private static final int MAX_LINES = 50;
    private static final Deque<String> LINES = new ArrayDeque<>();

    @Override
    public void start() {
        setOutputStream(new OutputStream() {
            @Override
            public void write(int b) {
                write(new byte[]{(byte) b}, 0, 1);
            }

            @Override
            public void write(byte[] bytes, int offset, int length) {
                synchronized (LINES) {
                    LINES.addLast(new String(bytes, offset, length, StandardCharsets.UTF_8));
                    if (LINES.size() > MAX_LINES) {
                        LINES.removeFirst();
                    }
                }
            }
        });
        super.start();
    }

    static String recent() {
        synchronized (LINES) {
            return String.join("", LINES);
        }
    }

    static void clear() {
        synchronized (LINES) {
            LINES.clear();
        }
    }
}
