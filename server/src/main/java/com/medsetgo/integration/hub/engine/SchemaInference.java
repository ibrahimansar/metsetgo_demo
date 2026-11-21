package com.medsetgo.integration.hub.engine;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the shape of a customer's payload so the admin can map from it without
 * reading API documentation: where the record arrays are, and which fields a
 * record has, with their types, a sample value and how often they are present.
 */
public final class SchemaInference {

    private static final int MAX_DEPTH = 6;

    private SchemaInference() {
    }

    public record RecordArray(String path, int count, List<String> sampleKeys) {
    }

    public record SourceField(String path, String type, String sample, int coverage) {
    }

    /** Every array of objects in the payload, largest first. The root array has path "". */
    public static List<RecordArray> recordArrays(JsonNode root) {
        List<RecordArray> out = new ArrayList<>();
        collectArrays(root, "", 0, out);
        out.sort((a, b) -> Integer.compare(b.count(), a.count()));
        return out;
    }

    private static void collectArrays(JsonNode node, String path, int depth, List<RecordArray> out) {
        if (node == null || depth > MAX_DEPTH) return;
        if (node.isArray()) {
            if (!node.isEmpty() && node.get(0).isObject()) {
                List<String> keys = new ArrayList<>();
                node.get(0).fieldNames().forEachRemaining(keys::add);
                out.add(new RecordArray(path, node.size(), keys.size() > 12 ? keys.subList(0, 12) : keys));
                // Nested arrays inside the first element are candidates too (headers with items).
                collectArrays(node.get(0), path + "[0]", depth + 1, out);
            }
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> e = fields.next();
                String key = e.getKey().contains(".") ? "['" + e.getKey() + "']" : e.getKey();
                collectArrays(e.getValue(), path.isEmpty() ? key : path + "." + key, depth + 1, out);
            }
        }
    }

    /** The best guess at where the records are: the largest array of objects, or the root. */
    public static String guessRecordsPath(JsonNode root) {
        if (root != null && root.isArray()) return "";
        List<RecordArray> arrays = recordArrays(root);
        return arrays.isEmpty() ? "" : arrays.get(0).path();
    }

    public static List<SourceField> fields(List<JsonNode> records, int sampleLimit) {
        Map<String, Acc> byPath = new LinkedHashMap<>();
        int examined = 0;
        for (JsonNode record : records) {
            if (examined++ >= sampleLimit) break;
            Map<String, JsonNode> leaves = new LinkedHashMap<>();
            flatten(record, "", 0, leaves);
            leaves.forEach((path, value) -> byPath.computeIfAbsent(path, p -> new Acc()).add(value));
        }
        int total = Math.max(1, Math.min(records.size(), sampleLimit));
        List<SourceField> out = new ArrayList<>();
        byPath.forEach((path, acc) -> out.add(new SourceField(path, acc.type(), acc.sample, Math.round(acc.present * 100f / total))));
        return out;
    }

    public static void flatten(JsonNode node, String prefix, int depth, Map<String, JsonNode> out) {
        if (node == null) return;
        if (depth > MAX_DEPTH) {
            out.put(prefix, node);
            return;
        }
        if (node.isObject()) {
            if (node.isEmpty() && !prefix.isEmpty()) out.put(prefix, node);
            node.fields().forEachRemaining(e -> {
                String key = e.getKey().contains(".") ? "['" + e.getKey() + "']" : e.getKey();
                flatten(e.getValue(), prefix.isEmpty() ? key : prefix + "." + key, depth + 1, out);
            });
        } else if (node.isArray()) {
            if (node.isEmpty()) {
                out.put(prefix, node);
            } else {
                flatten(node.get(0), prefix + "[0]", depth + 1, out);
            }
        } else {
            out.put(prefix, node);
        }
    }

    private static final class Acc {
        String sample;
        String firstType;
        boolean mixed;
        int present;

        void add(JsonNode value) {
            String t = typeOf(value);
            if (!"null".equals(t)) {
                present++;
                if (firstType == null) firstType = t;
                else if (!firstType.equals(t)) mixed = true;
            }
            if (sample == null || sample.isEmpty()) {
                String s = JsonPaths.asText(value);
                if (s != null && s.length() > 80) s = s.substring(0, 80) + "…";
                sample = s;
            }
        }

        String type() {
            if (firstType == null) return "null";
            return mixed ? "mixed" : firstType;
        }
    }

    static String typeOf(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) return "null";
        if (value.isTextual()) return "string";
        if (value.isIntegralNumber()) return "integer";
        if (value.isNumber()) return "number";
        if (value.isBoolean()) return "boolean";
        if (value.isArray()) return "array";
        return "object";
    }
}
