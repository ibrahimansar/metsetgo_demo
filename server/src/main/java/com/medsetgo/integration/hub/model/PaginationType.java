package com.medsetgo.integration.hub.model;

public enum PaginationType {
    NONE("Single request"),
    OFFSET("Offset + limit (e.g. $skip / $top, SKIP / MAXROWS)"),
    PAGE("Page number + page size"),
    NEXT_LINK("Follow a next-page URL in the response (e.g. d.__next, @odata.nextLink)");

    private final String label;

    PaginationType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
