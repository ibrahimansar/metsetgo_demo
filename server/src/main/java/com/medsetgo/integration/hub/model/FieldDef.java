package com.medsetgo.integration.hub.model;

import java.util.List;

/**
 * One field of MedsetGo's canonical data model.
 *
 * @param synonyms names this field commonly goes by in source systems; drives auto-mapping.
 */
public record FieldDef(
        String name,
        String label,
        FieldType type,
        boolean required,
        String description,
        List<String> allowedValues,
        String defaultValue,
        List<String> synonyms
) {
    static FieldDef req(String name, String label, FieldType type, String description, String... synonyms) {
        return new FieldDef(name, label, type, true, description, List.of(), null, List.of(synonyms));
    }

    static FieldDef opt(String name, String label, FieldType type, String defaultValue, String description, String... synonyms) {
        return new FieldDef(name, label, type, false, description, List.of(), defaultValue, List.of(synonyms));
    }

    FieldDef withAllowed(String... values) {
        return new FieldDef(name, label, type, required, description, List.of(values), defaultValue, synonyms);
    }
}
