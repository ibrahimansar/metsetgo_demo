package com.medsetgo.integration.hub.model;

/** What kind of system sits at the other end. Drives presets and UI hints only; the engine is generic. */
public enum SystemType {
    SAP_BAPI("SAP ECC / S/4HANA — BAPI/RFC via REST gateway"),
    SAP_ODATA("SAP S/4HANA — OData v2 API"),
    ORACLE_FUSION("Oracle Fusion Cloud — REST"),
    MICROSOFT_DYNAMICS("Microsoft Dynamics 365 — OData v4"),
    REST("Generic REST / JSON API"),
    OTHER("Other");

    private final String label;

    SystemType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
