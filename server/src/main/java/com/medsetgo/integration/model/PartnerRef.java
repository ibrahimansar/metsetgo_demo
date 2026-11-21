package com.medsetgo.integration.model;

public record PartnerRef(
        String id,
        String name,
        PartnerType type,
        String city,
        String country,
        /** For a surgeon, the hospital they operate at. */
        String parentId
) {
}
