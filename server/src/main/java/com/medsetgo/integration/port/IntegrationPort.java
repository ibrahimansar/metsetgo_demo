package com.medsetgo.integration.port;

import com.medsetgo.integration.Capability;

/**
 * Every adapter implements exactly one capability and declares which connector
 * it is. The registry resolves (tenant, capability) -> port at runtime, so a
 * customer can run SAP for material master and our native tables for billing.
 */
public interface IntegrationPort {

    Capability capability();

    /** Stable id used in tenant integration configuration, e.g. "mock", "sap-odata". */
    String connectorId();

    /** Human readable label shown in the integration dashboard. */
    String connectorLabel();

    /** Whether the data served by this port is mirrored from a remote system of record. */
    default boolean mirrored() {
        return true;
    }
}
