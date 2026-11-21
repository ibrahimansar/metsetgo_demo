package com.medsetgo.integration.hub.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.FieldDef;
import com.medsetgo.integration.hub.model.FieldMapping;
import com.medsetgo.integration.hub.model.TransformType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns one record of the customer's payload into one canonical record:
 * read each mapped source path, apply its transform, fall back to defaults,
 * coerce to the field's type and check the required fields are there.
 */
public final class MappingEngine {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final Set<String> TRUE_VALUES = Set.of("X", "Y", "YES", "TRUE", "1", "ON", "T");
    private static final Set<String> FALSE_VALUES = Set.of("", "N", "NO", "FALSE", "0", "OFF", "F", "-");

    private MappingEngine() {
    }

    public record MappedRecord(ObjectNode data, List<String> errors, String externalId) {
        public boolean valid() {
            return errors.isEmpty();
        }
    }

    public static MappedRecord map(JsonNode record, JsonNode context, CanonicalEntity entity, List<FieldMapping> mappings) {
        Map<String, FieldMapping> byTarget = mappings.stream()
                .filter(m -> m.getTargetField() != null)
                .collect(Collectors.toMap(FieldMapping::getTargetField, Function.identity(), (a, b) -> a));

        ObjectNode out = NODES.objectNode();
        List<String> errors = new ArrayList<>();

        for (FieldDef field : entity.getFields()) {
            FieldMapping mapping = byTarget.get(field.name());
            Object raw = null;
            String source = mapping == null ? null : mapping.getSourcePath();
            try {
                if (mapping != null) {
                    raw = transform(read(record, context, source, mapping.getTransform()), mapping, record, context);
                }
                if (isBlank(raw) && mapping != null && !isBlank(mapping.getDefaultValue())) {
                    raw = mapping.getDefaultValue();
                }
                if (isBlank(raw) && field.defaultValue() != null) {
                    raw = field.defaultValue();
                }
                if (isBlank(raw)) {
                    if (field.required()) {
                        errors.add(mapping == null
                                ? "%s is required but not mapped".formatted(field.name())
                                : "%s is required but %s is empty".formatted(field.name(), describe(mapping)));
                    }
                    out.putNull(field.name());
                    continue;
                }
                out.set(field.name(), coerce(raw, field));
            } catch (MappingException e) {
                errors.add("%s: %s".formatted(field.name(), e.getMessage()));
                out.putNull(field.name());
            }
        }

        String externalId = entity.keyFields().stream()
                .map(k -> out.path(k).isNull() || out.path(k).isMissingNode() ? "" : out.path(k).asText())
                .collect(Collectors.joining(":"));
        return new MappedRecord(out, errors, externalId);
    }

    private static String describe(FieldMapping m) {
        return switch (m.getTransform()) {
            case CONSTANT -> "the constant";
            case TEMPLATE -> "template " + m.getTransformArg();
            default -> "source '" + m.getSourcePath() + "'";
        };
    }

    private static Object read(JsonNode record, JsonNode context, String path, TransformType transform) {
        if (transform == TransformType.CONSTANT || transform == TransformType.TEMPLATE) return null;
        if (path == null || path.isBlank()) return null;
        if (path.equals("$context")) return JsonPaths.toJava(context);
        if (path.startsWith("$context.")) {
            return context == null ? null : JsonPaths.toJava(JsonPaths.read(context, path.substring(9)));
        }
        return JsonPaths.toJava(JsonPaths.read(record, path));
    }

    static Object transform(Object value, FieldMapping mapping, JsonNode record, JsonNode context) {
        String text = value == null ? null : (value instanceof BigDecimal d ? d.stripTrailingZeros().toPlainString() : value.toString());
        String arg = mapping.getTransformArg();
        return switch (mapping.getTransform()) {
            case NONE -> value;
            case TRIM -> text == null ? null : text.trim();
            case UPPERCASE -> text == null ? null : text.toUpperCase(Locale.ROOT);
            case LOWERCASE -> text == null ? null : text.toLowerCase(Locale.ROOT);
            case STRIP_LEADING_ZEROS -> text == null ? null : Transforms.stripLeadingZeros(text);
            case TO_NUMBER -> isBlank(text) ? null : parseDecimal(text);
            case TO_INTEGER -> isBlank(text) ? null : parseDecimal(text).setScale(0, RoundingMode.HALF_UP);
            case TO_BOOLEAN -> parseBoolean(text);
            case NOT_EMPTY -> !isBlank(text);
            case VALUE_MAP -> Transforms.valueMap(text, arg);
            case CONSTANT -> arg;
            case TEMPLATE -> TemplateEngine.renderString(arg, new TemplateEngine.Scope(record, record, context));
        };
    }

    static JsonNode coerce(Object raw, FieldDef field) {
        String text = raw instanceof BigDecimal d ? d.stripTrailingZeros().toPlainString() : raw.toString().trim();
        return switch (field.type()) {
            case STRING -> NODES.textNode(raw.toString().trim());
            case INTEGER -> {
                BigDecimal d = raw instanceof BigDecimal b ? b : parseDecimal(text);
                if (d.stripTrailingZeros().scale() > 0) {
                    throw new MappingException("'" + text + "' is not a whole number — use TO_INTEGER to round");
                }
                yield NODES.numberNode(d.intValue());
            }
            case DECIMAL -> NODES.numberNode(raw instanceof BigDecimal b ? b : parseDecimal(text));
            case BOOLEAN -> NODES.booleanNode(raw instanceof Boolean b ? b : parseBoolean(text));
            case ENUM -> {
                String upper = text.toUpperCase(Locale.ROOT);
                if (!field.allowedValues().contains(upper)) {
                    throw new MappingException("'%s' is not one of %s — add a VALUE_MAP transform"
                            .formatted(text, String.join(", ", field.allowedValues())));
                }
                yield NODES.textNode(upper);
            }
        };
    }

    private static BigDecimal parseDecimal(String text) {
        String cleaned = text.trim();
        // SAP writes negatives as "12.000-".
        if (cleaned.endsWith("-")) cleaned = "-" + cleaned.substring(0, cleaned.length() - 1);
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            throw new MappingException("'" + text + "' is not a number");
        }
    }

    private static Boolean parseBoolean(String text) {
        String t = text == null ? "" : text.trim().toUpperCase(Locale.ROOT);
        if (TRUE_VALUES.contains(t)) return true;
        if (FALSE_VALUES.contains(t)) return false;
        throw new MappingException("'" + text + "' is not a recognisable yes/no — use NOT_EMPTY or VALUE_MAP");
    }

    private static boolean isBlank(Object o) {
        return o == null || (o instanceof String s && s.isBlank());
    }

    public static class MappingException extends RuntimeException {
        public MappingException(String message) {
            super(message);
        }
    }
}
