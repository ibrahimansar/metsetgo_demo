package com.medsetgo.integration.hub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** One target field of our canonical model, and where to find it in the customer's payload. */
@Embeddable
public class FieldMapping {

    private String targetField;

    /** Dot path into the source record, e.g. {@code MATNR}, {@code address.city}, {@code items[0].qty}, {@code $context.id}. */
    @Column(length = 500)
    private String sourcePath;

    @Enumerated(EnumType.STRING)
    private TransformType transform = TransformType.NONE;

    @Column(length = 2000)
    private String transformArg;

    private String defaultValue;

    public FieldMapping() {
    }

    public FieldMapping(String targetField, String sourcePath, TransformType transform, String transformArg, String defaultValue) {
        this.targetField = targetField;
        this.sourcePath = sourcePath;
        this.transform = transform == null ? TransformType.NONE : transform;
        this.transformArg = transformArg;
        this.defaultValue = defaultValue;
    }

    public static FieldMapping of(String target, String source) {
        return new FieldMapping(target, source, TransformType.NONE, null, null);
    }

    public static FieldMapping of(String target, String source, TransformType transform) {
        return new FieldMapping(target, source, transform, null, null);
    }

    public static FieldMapping of(String target, String source, TransformType transform, String arg) {
        return new FieldMapping(target, source, transform, arg, null);
    }

    public String getTargetField() { return targetField; }
    public void setTargetField(String targetField) { this.targetField = targetField; }
    public String getSourcePath() { return sourcePath; }
    public void setSourcePath(String sourcePath) { this.sourcePath = sourcePath; }
    public TransformType getTransform() { return transform == null ? TransformType.NONE : transform; }
    public void setTransform(TransformType transform) { this.transform = transform; }
    public String getTransformArg() { return transformArg; }
    public void setTransformArg(String transformArg) { this.transformArg = transformArg; }
    public String getDefaultValue() { return defaultValue; }
    public void setDefaultValue(String defaultValue) { this.defaultValue = defaultValue; }
}
