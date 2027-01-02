package io.libraryhub.observability;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributeType;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Removes customer data from traces and metrics. Spring records the full address of outgoing calls, and links carry such
 * data: {@code "/kyc?pan=" + pan} would even become a label in Prometheus.
 */
final class DataCleaner {

    /** Kept: http://host/path. Dropped: user:password@ and ?query. */
    private static final Pattern URL = Pattern.compile("(?i)\\b(https?://)(?:[^/?#\\s\"@]+@)?([^\\s\"?#]*)(?:[?#][^\\s\"]*)?");
    /** Spring's name for the path template of a call, which is only a template if the service used one. */
    static final String PATH = "uri";
    private static final String FAILED = "[removed: masking failed]";

    private final List<TraceValueMasker> maskers;

    DataCleaner(List<TraceValueMasker> maskers) {
        this.maskers = List.copyOf(maskers);
    }

    SpanData clean(SpanData span) {
        Attributes attributes = clean(span.getAttributes());
        List<EventData> events = span.getEvents().stream().map(this::clean).toList();
        StatusData status = StatusData.create(span.getStatus().getStatusCode(), clean(span.getStatus().getDescription()));
        return new DelegatingSpanData(span) {
            @Override
            public Attributes getAttributes() {
                return attributes;
            }

            @Override
            public List<EventData> getEvents() {
                return events;
            }

            @Override
            public StatusData getStatus() {
                return status;
            }
        };
    }

    /** Errors are events: their message and stack trace are attributes. */
    private EventData clean(EventData event) {
        return EventData.create(event.getEpochNanos(), event.getName(), clean(event.getAttributes()), event.getTotalAttributeCount());
    }

    @SuppressWarnings("unchecked")
    private Attributes clean(Attributes attributes) {
        AttributesBuilder cleaned = attributes.toBuilder();
        attributes.forEach((key, value) -> {
            if (key.getType() == AttributeType.STRING) {
                cleaned.put((AttributeKey<String>) key, key.getKey().equals(PATH) ? cleanPath((String) value) : clean((String) value));
            } else if (key.getType() == AttributeType.STRING_ARRAY) {
                cleaned.put((AttributeKey<List<String>>) key, ((List<String>) value).stream().map(this::clean).toList());
            }
        });
        return cleaned.build();
    }

    String cleanPath(String path) {
        int query = path.indexOf('?');
        return clean(query < 0 ? path : path.substring(0, query));
    }

    String clean(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        try {
            String cleaned = value.contains("://") ? URL.matcher(value).replaceAll("$1$2") : value;
            for (TraceValueMasker masker : maskers) {
                cleaned = masker.mask(cleaned);
            }
            return cleaned;
        } catch (RuntimeException e) {
            return FAILED; // losing a value is better than leaking it
        }
    }
}
