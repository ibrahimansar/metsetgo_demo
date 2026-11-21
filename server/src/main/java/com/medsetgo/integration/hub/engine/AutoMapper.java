package com.medsetgo.integration.hub.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.FieldDef;
import com.medsetgo.integration.hub.model.FieldMapping;
import com.medsetgo.integration.hub.model.TransformType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Proposes a mapping from the discovered source fields: name and synonym
 * matching (MATNR, MAKTX, KUNNR... as well as the obvious English names), plus
 * the transform the sample values suggest — leading zeros, SAP "X" flags,
 * "2.000" quantities, and value maps for enumerations.
 */
public final class AutoMapper {

    private AutoMapper() {
    }

    public static List<FieldMapping> suggest(CanonicalEntity entity, List<SchemaInference.SourceField> fields,
                                             List<JsonNode> records, boolean fanOut) {
        List<FieldMapping> out = new ArrayList<>();
        for (FieldDef target : entity.getFields()) {
            if (fanOut && target.name().equals("kitTemplateId")) {
                out.add(FieldMapping.of("kitTemplateId", "$context.id"));
                continue;
            }
            SchemaInference.SourceField best = null;
            int bestScore = 0;
            for (SchemaInference.SourceField field : fields) {
                int score = score(target, field.path());
                if (score > bestScore) {
                    bestScore = score;
                    best = field;
                }
            }
            if (best == null || bestScore < 30) continue;
            FieldMapping mapping = FieldMapping.of(target.name(), best.path());
            suggestTransform(target, best, records, mapping);
            out.add(mapping);
        }
        return out;
    }

    static int score(FieldDef target, String path) {
        String unindexed = path.replaceAll("\\[[^]]*]", "");
        String leaf = normalise(leaf(path));
        String full = normalise(unindexed);
        if (leaf.isEmpty()) return 0;
        List<String> names = new ArrayList<>();
        names.add(target.name());
        names.addAll(target.synonyms());
        int best = 0;
        for (int i = 0; i < names.size(); i++) {
            String candidate = normalise(names.get(i));
            if (candidate.isEmpty() || candidate.startsWith("context")) continue;
            int s = 0;
            if (leaf.equals(candidate)) s = 100 - Math.min(i, 20);
            else if (candidate.length() >= 4 && leaf.contains(candidate)) s = 45;
            else if (candidate.length() >= 5 && full.contains(candidate)) s = 40;
            else if (leaf.length() >= 4 && candidate.contains(leaf)) s = 35;
            best = Math.max(best, s);
        }
        // A bare "name" inside "manufacturer.name" is the manufacturer's name, not the record's:
        // prefer shallow fields, and top-level fields over ones inside nested arrays.
        best -= 8 * (int) unindexed.chars().filter(c -> c == '.').count();
        if (path.contains("[")) best -= 10;
        return best;
    }

    /** Fields that are identifiers, where SAP's zero padding is noise. A GTIN's leading zeros are not. */
    private static boolean identifier(FieldDef target) {
        return target.name().equals("id") || target.name().endsWith("Id");
    }

    private static void suggestTransform(FieldDef target, SchemaInference.SourceField source, List<JsonNode> records,
                                         FieldMapping mapping) {
        String sample = source.sample() == null ? "" : source.sample();
        switch (target.type()) {
            case STRING -> {
                if (identifier(target) && sample.matches("0{2,}\\d+") && sample.length() >= 8) {
                    mapping.setTransform(TransformType.STRIP_LEADING_ZEROS);
                }
            }
            case INTEGER -> {
                if (!"integer".equals(source.type())) mapping.setTransform(TransformType.TO_INTEGER);
            }
            case DECIMAL -> {
                if (!"integer".equals(source.type()) && !"number".equals(source.type())) mapping.setTransform(TransformType.TO_NUMBER);
            }
            case BOOLEAN -> {
                if (!"boolean".equals(source.type())) mapping.setTransform(TransformType.TO_BOOLEAN);
            }
            case ENUM -> {
                Set<String> distinct = new LinkedHashSet<>();
                for (JsonNode r : records) {
                    String v = JsonPaths.asText(JsonPaths.read(r, source.path()));
                    if (v != null && !v.isBlank()) distinct.add(v.trim());
                    if (distinct.size() > 25) break;
                }
                boolean allAllowed = distinct.stream().allMatch(v -> target.allowedValues().contains(v.toUpperCase(Locale.ROOT)));
                if (!allAllowed) {
                    List<String> pairs = new ArrayList<>();
                    for (String v : distinct) pairs.add(v + "=" + guessEnum(v, target));
                    mapping.setTransform(TransformType.VALUE_MAP);
                    mapping.setTransformArg(String.join(";", pairs));
                }
            }
        }
    }

    static String guessEnum(String value, FieldDef target) {
        String v = value.toUpperCase(Locale.ROOT);
        for (String allowed : target.allowedValues()) {
            if (v.equals(allowed)) return allowed;
        }
        if (target.allowedValues().contains("IMPLANT")) {
            if (v.contains("IMP") || v.contains("CONS") || v.equals("FERT") || v.equals("HAWA")) return "IMPLANT";
            if (v.contains("INS") || v.contains("TOOL") || v.contains("INST") || v.equals("ERSA")) return "INSTRUMENT";
        }
        if (target.allowedValues().contains("HOSPITAL")) {
            if (v.contains("HOS") || v.contains("CLIN") || v.contains("ORG") || v.equals("2")) return "HOSPITAL";
            if (v.contains("SUR") || v.contains("DOC") || v.contains("PHY") || v.equals("1")) return "SURGEON";
            if (v.contains("REP") || v.contains("SAL") || v.contains("EMP") || v.contains("AGENT")) return "SALES_REP";
        }
        return "";
    }

    private static String leaf(String path) {
        String p = path.replaceAll("\\[[^]]*]", "");
        int dot = p.lastIndexOf('.');
        String leaf = dot >= 0 ? p.substring(dot + 1) : p;
        return leaf.replace("'", "");
    }

    static String normalise(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
