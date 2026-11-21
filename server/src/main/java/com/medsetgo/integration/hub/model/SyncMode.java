package com.medsetgo.integration.hub.model;

public enum SyncMode {
    /** The response is the whole truth: anything this endpoint mirrored before and did not return now is removed. */
    FULL,
    /** Only add and update. For delta feeds that return changed records only. */
    UPSERT
}
