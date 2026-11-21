package com.medsetgo.integration.hub.model;

public enum TransformType {
    NONE("Use as is"),
    TRIM("Trim whitespace"),
    UPPERCASE("Upper case"),
    LOWERCASE("Lower case"),
    STRIP_LEADING_ZEROS("Strip leading zeros (SAP MATNR / KUNNR)"),
    TO_NUMBER("Parse as decimal"),
    TO_INTEGER("Parse as integer (\"2.000\" → 2)"),
    TO_BOOLEAN("Parse as boolean (X / Y / true / 1 → true)"),
    NOT_EMPTY("True when the source has any value"),
    VALUE_MAP("Map values, e.g. ZIMP=IMPLANT;ZINS=INSTRUMENT;*=INSTRUMENT"),
    CONSTANT("Fixed value (source ignored)"),
    TEMPLATE("Template over the record, e.g. {{WERKS}}-{{LGORT}}");

    private final String label;

    TransformType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
