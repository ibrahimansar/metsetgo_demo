package com.medsetgo.integration.hub.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders request bodies, paths and query values from our data into the
 * customer's shape.
 *
 * <pre>
 * "{{caseNumber}}"                       value from the current scope
 * "{{$root.partnerId}}"                  from the top-level request inside an $each
 * "{{$context.id|pad:18}}"               fan-out parent record
 * "{{$now.date}}" / "{{$now.sap}}"       today as 2026-11-13 / 20261113
 * {"$each": "lines", "$template": {...}} one array element per item
 * </pre>
 * Filters: upper, lower, trim, pad:N, strip0, map:A=B,C=D,*=X, default:X, number, int, fixed:N.
 * A string that is exactly one placeholder keeps the value's JSON type.
 */
public final class TemplateEngine {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([^}]+?)\\s*}}");
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private TemplateEngine() {
    }

    public record Scope(JsonNode current, JsonNode root, JsonNode context) {
        public static Scope of(JsonNode node) {
            return new Scope(node, node, null);
        }

        Scope with(JsonNode item) {
            return new Scope(item, root, context);
        }
    }

    public static String renderString(String template, Scope scope) {
        if (template == null) return null;
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = JsonPaths.asText(evaluate(m.group(1), scope));
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? "" : value));
        }
        m.appendTail(out);
        return out.toString();
    }

    public static JsonNode renderJson(JsonNode template, Scope scope) {
        if (template == null) return null;
        if (template.isObject()) {
            if (template.has("$each")) {
                ArrayNode array = NODES.arrayNode();
                JsonNode source = resolve(template.get("$each").asText(), scope);
                JsonNode itemTemplate = template.has("$template") ? template.get("$template") : NODES.textNode("{{$item}}");
                if (source.isArray()) {
                    for (JsonNode item : source) {
                        array.add(renderJson(itemTemplate, scope.with(item)));
                    }
                }
                return array;
            }
            ObjectNode out = NODES.objectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = template.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> e = fields.next();
                out.set(renderString(e.getKey(), scope), renderJson(e.getValue(), scope));
            }
            return out;
        }
        if (template.isArray()) {
            ArrayNode out = NODES.arrayNode();
            template.forEach(t -> out.add(renderJson(t, scope)));
            return out;
        }
        if (template.isTextual()) {
            String text = template.asText();
            Matcher whole = PLACEHOLDER.matcher(text);
            if (whole.matches()) {
                JsonNode value = evaluate(whole.group(1), scope);
                return value == null || value.isMissingNode() ? NODES.nullNode() : value;
            }
            return NODES.textNode(renderString(text, scope));
        }
        return template;
    }

    /** {@code path|filter:arg|filter} */
    static JsonNode evaluate(String expression, Scope scope) {
        String[] parts = expression.split("\\|");
        JsonNode value = resolve(parts[0].trim(), scope);
        for (int i = 1; i < parts.length; i++) {
            value = applyFilter(parts[i].trim(), value);
        }
        return value;
    }

    static JsonNode resolve(String path, Scope scope) {
        if (path.equals("$item") || path.equals("$")) return scope.current();
        if (path.startsWith("$now")) {
            ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
            return switch (path) {
                case "$now.sap" -> NODES.textNode(now.format(DateTimeFormatter.BASIC_ISO_DATE).substring(0, 8));
                case "$now.iso" -> NODES.textNode(now.format(DateTimeFormatter.ISO_INSTANT));
                case "$now.year" -> NODES.textNode(String.valueOf(now.getYear()));
                default -> NODES.textNode(LocalDate.now(ZoneOffset.UTC).toString());
            };
        }
        if (path.equals("$root")) return scope.root();
        if (path.startsWith("$root.")) return JsonPaths.read(scope.root(), path.substring(6));
        if (path.equals("$context")) return scope.context() == null ? MissingNode.getInstance() : scope.context();
        if (path.startsWith("$context.")) {
            return scope.context() == null ? MissingNode.getInstance() : JsonPaths.read(scope.context(), path.substring(9));
        }
        JsonNode found = JsonPaths.read(scope.current(), path);
        if (found.isMissingNode() && scope.root() != null && scope.root() != scope.current()) {
            found = JsonPaths.read(scope.root(), path);
        }
        return found;
    }

    static JsonNode applyFilter(String filter, JsonNode value) {
        int colon = filter.indexOf(':');
        String name = colon < 0 ? filter : filter.substring(0, colon);
        String arg = colon < 0 ? "" : filter.substring(colon + 1);
        String text = JsonPaths.asText(value);

        return switch (name) {
            case "upper" -> text == null ? value : NODES.textNode(text.toUpperCase());
            case "lower" -> text == null ? value : NODES.textNode(text.toLowerCase());
            case "trim" -> text == null ? value : NODES.textNode(text.trim());
            case "strip0" -> text == null ? value : NODES.textNode(Transforms.stripLeadingZeros(text));
            case "pad" -> {
                if (text == null) yield value;
                int width = Integer.parseInt(arg.trim());
                yield NODES.textNode(text.length() >= width ? text : "0".repeat(width - text.length()) + text);
            }
            case "default" -> text == null || text.isEmpty() ? NODES.textNode(arg) : value;
            case "map" -> {
                String mapped = Transforms.valueMap(text, arg);
                yield mapped == null ? NODES.nullNode() : NODES.textNode(mapped);
            }
            case "number" -> text == null ? value : NODES.numberNode(new BigDecimal(text.trim()));
            case "int" -> text == null ? value : NODES.numberNode(new BigDecimal(text.trim()).setScale(0, RoundingMode.HALF_UP).intValueExact());
            case "fixed" -> text == null ? value
                    : NODES.textNode(new BigDecimal(text.trim()).setScale(Integer.parseInt(arg.trim()), RoundingMode.HALF_UP).toPlainString());
            default -> throw new IllegalArgumentException("Unknown template filter '" + name + "'");
        };
    }
}
