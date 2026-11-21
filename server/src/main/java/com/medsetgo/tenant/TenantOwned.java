package com.medsetgo.tenant;

/** An operational row that belongs to exactly one customer. */
public interface TenantOwned {

    String getTenantId();
}
