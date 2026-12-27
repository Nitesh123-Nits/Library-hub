package io.piishield.spring.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.encoder.Encoder;
import ch.qos.logback.core.encoder.EncoderBase;
import ch.qos.logback.core.encoder.LayoutWrappingEncoder;
import io.piishield.core.PiiMasker;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Masks the finished log line. Working on the encoder's output, not on the message, also covers arguments,
 * MDC values, key-value pairs and stack traces, for both plain and structured JSON logs.
 */
final class MaskingEncoder extends EncoderBase<ILoggingEvent> {

    private final Encoder<ILoggingEvent> delegate;
    private final PiiMasker masker;
    private final Charset charset;

    MaskingEncoder(Encoder<ILoggingEvent> delegate, PiiMasker masker) {
        this.delegate = delegate;
        this.masker = masker;
        this.charset = charsetOf(delegate);
    }

    @Override
    public byte[] encode(ILoggingEvent event) {
        byte[] encoded = delegate.encode(event);
        if (encoded == null || encoded.length == 0) {
            return encoded;
        }
        try {
            String line = new String(encoded, charset);
            String masked = masker.mask(line);
            return masked == line ? encoded : masked.getBytes(charset);
        } catch (RuntimeException | StackOverflowError e) {
            // Fail closed: losing one line is better than leaking it.
            addError("PII masking failed; log line dropped", e);
            return ("{\"level\":\"ERROR\",\"message\":\"[PII-SHIELD] log line dropped, masking failed: "
                    + e.getClass().getSimpleName() + "\"}" + System.lineSeparator()).getBytes(charset);
        }
    }

    private static Charset charsetOf(Encoder<ILoggingEvent> encoder) {
        if (encoder instanceof LayoutWrappingEncoder<ILoggingEvent> layoutEncoder) {
            return layoutEncoder.getCharset() != null ? layoutEncoder.getCharset() : Charset.defaultCharset();
        }
        return StandardCharsets.UTF_8;
    }

    @Override
    public byte[] headerBytes() {
        return delegate.headerBytes();
    }

    @Override
    public byte[] footerBytes() {
        return delegate.footerBytes();
    }

    @Override
    public void start() {
        delegate.start();
        super.start();
    }

    @Override
    public void stop() {
        delegate.stop();
        super.stop();
    }
}
