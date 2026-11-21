package com.medsetgo.domain.model;

/**
 * What a representative put on the booking. A kit is a whole tray that gets
 * reserved as a physical unit; a material is a loose line picked straight off
 * the shelf, with no tray and no BOM behind it.
 */
public enum CaseItemType {
    KIT,
    MATERIAL
}
