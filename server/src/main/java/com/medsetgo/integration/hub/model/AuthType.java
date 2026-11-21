package com.medsetgo.integration.hub.model;

public enum AuthType {
    NONE("No authentication"),
    BASIC("HTTP Basic (username / password)"),
    API_KEY("API key in a header or query parameter"),
    BEARER_TOKEN("Static bearer token"),
    OAUTH2_CLIENT_CREDENTIALS("OAuth 2.0 — client credentials"),
    OAUTH2_PASSWORD("OAuth 2.0 — resource owner password"),
    OAUTH2_AUTHORIZATION_CODE("OAuth 2.0 — authorization code (interactive consent)");

    private final String label;

    AuthType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isOAuth() {
        return name().startsWith("OAUTH2_");
    }
}
