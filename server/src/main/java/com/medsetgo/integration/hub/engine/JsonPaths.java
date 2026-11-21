package com.medsetgo.integration.hub.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * A deliberately small path language over JSON, enough for every payload shape
 * we have met: {@code d.results}, {@code RETURN[0].MESSAGE}, {@code items[*].qty},
 * {@code ['@odata.nextLink']}. A key that itself contains dots (OData's
 * {@code @odata.nextLink}) also resolves without quoting: at each object the
 * longest run of segments that is a literal key wins.
 */
public final class JsonPaths {

    private JsonPaths() {
    }

    /** Every node the path reaches; more than one only through {@code [*]}. */
    public static List<JsonNode> readAll(JsonNode root, String path) {
        List<JsonNode> current = new ArrayList<>();
        if (root == null) return current;
        current.add(root);
        if (path == null || path.isBlank() || path.equals("$")) return current;

        List<String> segments = split(path.startsWith("$.") ? path.substring(2) : path);
        return walk(current, segments, 0);
    }

    public static JsonNode read(JsonNode root, String path) {
        List<JsonNode> all = readAll(root, path);
        return all.isEmpty() ? MissingNode.getInstance() : all.get(0);
    }

    private static List<JsonNode> walk(List<JsonNode> nodes, List<String> segments, int index) {
        if (index >= segments.size()) return nodes;
        List<JsonNode> next = new ArrayList<>();
        for (JsonNode node : nodes) {
            // Longest literal key first, so "@odata.nextLink" beats "@odata" then "nextLink".
            boolean matched = false;
            if (node.isObject()) {
                for (int end = segments.size(); end > index + 1; end--) {
                    String joined = String.join(".", segments.subList(index, end));
                    if (!hasIndex(joined) && node.has(joined)) {
                        next.addAll(walk(List.of(node.get(joined)), segments, end));
                        matched = true;
                        break;
                    }
                }
            }
            if (!matched) {
                for (JsonNode child : step(node, segments.get(index))) {
                    next.addAll(walk(List.of(child), segments, index + 1));
                }
            }
        }
        return next;
    }

    private static boolean hasIndex(String s) {
        return s.contains("[");
    }

    /** One segment: {@code name}, {@code name[2]}, {@code name[*]}, {@code [0]}, {@code ['quoted.key']}. */
    private static List<JsonNode> step(JsonNode node, String segment) {
        List<JsonNode> out = new ArrayList<>();
        String name = segment;
        String indexes = "";
        int bracket = segment.indexOf('[');
        if (bracket >= 0 && !segment.startsWith("['")) {
            name = segment.substring(0, bracket);
            indexes = segment.substring(bracket);
        }
        if (segment.startsWith("['") && segment.endsWith("']")) {
            name = segment.substring(2, segment.length() - 2);
        }

        JsonNode target = node;
        if (!name.isEmpty()) {
            if (!target.isObject() || !target.has(name)) return out;
            target = target.get(name);
        }

        List<JsonNode> current = List.of(target);
        while (!indexes.isEmpty()) {
            int close = indexes.indexOf(']');
            if (close < 0) break;
            String idx = indexes.substring(1, close).trim();
            indexes = indexes.substring(close + 1);
            List<JsonNode> expanded = new ArrayList<>();
            for (JsonNode n : current) {
                if (!n.isArray()) continue;
                if (idx.equals("*")) {
                    n.forEach(expanded::add);
                } else {
                    try {
                        int i = Integer.parseInt(idx);
                        if (i < 0) i = n.size() + i;
                        if (i >= 0 && i < n.size()) expanded.add(n.get(i));
                    } catch (NumberFormatException ignored) {
                        // Not an index: nothing matches.
                    }
                }
            }
            current = expanded;
        }
        out.addAll(current);
        return out;
    }

    static List<String> split(String path) {
        List<String> segments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuote = false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '\'' ) inQuote = !inQuote;
            if (c == '.' && !inQuote) {
                if (!current.isEmpty()) segments.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (!current.isEmpty()) segments.add(current.toString());
        return segments;
    }

    /** A JSON leaf as the plain Java value transforms work on. Containers come back as their JSON text. */
    public static Object toJava(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        if (node.isTextual()) return node.asText();
        if (node.isBoolean()) return node.booleanValue();
        if (node.isNumber()) return node.decimalValue();
        return node.toString();
    }

    public static String asText(JsonNode node) {
        Object value = toJava(node);
        if (value == null) return null;
        if (value instanceof BigDecimal d) return d.stripTrailingZeros().toPlainString();
        return value.toString();
    }

    /** The records an endpoint returned: an array's elements, or a single object as one record. */
    public static List<JsonNode> records(JsonNode root, String recordsPath) {
        List<JsonNode> found = readAll(root, recordsPath);
        List<JsonNode> records = new ArrayList<>();
        for (JsonNode node : found) {
            if (node.isArray()) node.forEach(records::add);
            else if (node.isObject()) records.add(node);
        }
        return records;
    }
}
