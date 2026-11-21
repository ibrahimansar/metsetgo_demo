package com.medsetgo.integration.hub.http;

import java.util.List;
import java.util.Map;

public record HttpResult(
        String method,
        String url,
        int status,
        Map<String, List<String>> headers,
        String body,
        long durationMs,
        String requestBody
) {
    public boolean ok() {
        return status >= 200 && status < 300;
    }

    public String header(String name) {
        return headers.entrySet().stream()
                .filter(e -> e.getKey() != null && e.getKey().equalsIgnoreCase(name))
                .flatMap(e -> e.getValue().stream())
                .findFirst()
                .orElse(null);
    }

    public String bodySnippet(int max) {
        if (body == null) return "";
        return body.length() <= max ? body : body.substring(0, max) + "… (" + body.length() + " chars)";
    }
}
