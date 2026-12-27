package io.piishield.spring.web;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.BeanPropertyWriter;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import io.piishield.core.PiiType;
import io.piishield.core.Sensitive;

import java.io.IOException;
import java.util.Collection;
import java.util.List;

/**
 * Masks {@link Sensitive} properties. Deliberately not a Spring bean: Boot would register it on the shared
 * ObjectMapper, and masked values would then reach partner APIs, Kafka and Redis.
 */
final class SensitiveJacksonModule extends SimpleModule {

    SensitiveJacksonModule() {
        super("pii-shield");
        setSerializerModifier(new BeanSerializerModifier() {
            @Override
            public List<BeanPropertyWriter> changeProperties(SerializationConfig config, BeanDescription bean,
                                                             List<BeanPropertyWriter> properties) {
                for (BeanPropertyWriter property : properties) {
                    Sensitive sensitive = property.getAnnotation(Sensitive.class);
                    if (sensitive == null) {
                        continue;
                    }
                    if (property.hasSerializer()) {
                        throw new IllegalStateException("@Sensitive cannot be combined with a custom serializer on "
                                + bean.getBeanClass().getName() + "." + property.getName());
                    }
                    property.assignSerializer(new MaskingSerializer(sensitive.value()));
                }
                return properties;
            }
        });
    }

    /** Text and numbers are masked, lists element by element; any other type is fully redacted. */
    private static final class MaskingSerializer extends JsonSerializer<Object> {
        private final PiiType type;

        MaskingSerializer(PiiType type) {
            this.type = type;
        }

        @Override
        public void serialize(Object value, JsonGenerator generator, SerializerProvider provider) throws IOException {
            if (value == null) {
                generator.writeNull();
            } else if (value instanceof CharSequence || value instanceof Number) {
                generator.writeString(type.mask(value.toString()));
            } else if (value instanceof Collection<?> values) {
                generator.writeStartArray();
                for (Object element : values) {
                    serialize(element, generator, provider);
                }
                generator.writeEndArray();
            } else {
                generator.writeString(PiiType.SECRET.mask("x"));
            }
        }

        @Override
        public boolean isEmpty(SerializerProvider provider, Object value) {
            return value == null || value instanceof CharSequence text && text.isEmpty()
                    || value instanceof Collection<?> values && values.isEmpty();
        }
    }
}
