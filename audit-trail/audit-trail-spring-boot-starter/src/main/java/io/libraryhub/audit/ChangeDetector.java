package io.libraryhub.audit;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ser.BeanPropertyWriter;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;

import java.io.IOException;
import java.util.List;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

/** Compares two snapshots field by field. Nested objects and lists count as one field. */
final class ChangeDetector {

    private final ObjectMapper mapper;

    ChangeDetector(ObjectMapper applicationMapper, UnaryOperator<String> fingerprint) {
        this.mapper = applicationMapper.copy();
        // Amounts are stored as they were: 1000.00, not 1E+3
        this.mapper.configure(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false);
        this.mapper.configure(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN, true);
        this.mapper.registerModule(new MaskingModule(applicationMapper, fingerprint));
    }

    /** Freezes the state now: the caller may go on to modify the object it passed. */
    ObjectNode freeze(Object state) {
        if (state == null || state instanceof ObjectNode) {
            return (ObjectNode) state;
        }
        JsonNode node = mapper.valueToTree(state);
        if (!(node instanceof ObjectNode object)) {
            throw new IllegalArgumentException("An audit snapshot must be an object with fields, not " + state.getClass().getName());
        }
        return object;
    }

    /** @return JSON of the changed fields, or null when there was no state to compare */
    String changes(ObjectNode before, ObjectNode after) {
        if (before == null && after == null) {
            return null;
        }
        ObjectNode changes = mapper.createObjectNode();
        TreeSet<String> names = new TreeSet<>();
        if (before != null) {
            before.fieldNames().forEachRemaining(names::add);
        }
        if (after != null) {
            after.fieldNames().forEachRemaining(names::add);
        }
        for (String name : names) {
            JsonNode from = valueOf(before, name);
            JsonNode to = valueOf(after, name);
            if (!from.equals(ChangeDetector::compareNumbers, to)) {
                changes.putObject(name).<ObjectNode>set("from", from).set("to", to);
            }
        }
        try {
            return mapper.writeValueAsString(changes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write audit changes", e);
        }
    }

    private JsonNode valueOf(ObjectNode state, String name) {
        JsonNode value = state == null ? null : state.get(name);
        return value == null ? mapper.nullNode() : value;
    }

    /** 1000 and 1000.00 are the same amount. */
    private static int compareNumbers(JsonNode a, JsonNode b) {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue());
        }
        return a.equals(b) ? 0 : 1;
    }

    private static final class MaskingModule extends SimpleModule {

        MaskingModule(ObjectMapper plain, UnaryOperator<String> fingerprint) {
            super("audit-trail-masking");
            JsonSerializer<Object> masking = new JsonSerializer<>() {
                @Override
                public void serialize(Object value, JsonGenerator generator, SerializerProvider provider) throws IOException {
                    generator.writeString(fingerprint.apply(plain.writeValueAsString(value)));
                }
            };
            setSerializerModifier(new BeanSerializerModifier() {
                @Override
                public List<BeanPropertyWriter> changeProperties(SerializationConfig config, BeanDescription bean,
                                                                 List<BeanPropertyWriter> properties) {
                    for (BeanPropertyWriter property : properties) {
                        if (property.getAnnotation(AuditMasked.class) != null) {
                            if (property.hasSerializer()) {
                                throw new IllegalStateException("@AuditMasked cannot be combined with a custom serializer on "
                                        + bean.getBeanClass().getName() + "." + property.getName());
                            }
                            property.assignSerializer(masking);
                        }
                    }
                    return properties;
                }
            });
        }
    }
}
