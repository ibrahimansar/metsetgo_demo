package com.medsetgo.integration.hub.http;

import java.util.LinkedHashMap;
import java.util.Map;

/** A request relative to a connection: path (or absolute URL for next links), extra query and headers, body. */
public record HttpCall(String method, String pathOrUrl, Map<String, String> query, Map<String, String> headers, String body) {

    public HttpCall {
        method = method == null ? "GET" : method.toUpperCase();
        query = query == null ? new LinkedHashMap<>() : new LinkedHashMap<>(query);
        headers = headers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(headers);
    }

    public static HttpCall get(String path) {
        return new HttpCall("GET", path, null, null, null);
    }
}
