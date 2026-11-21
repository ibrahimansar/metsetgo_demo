package com.medsetgo.integration.hub.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.hub.engine.JsonPaths;
import com.medsetgo.integration.hub.engine.TemplateEngine;
import com.medsetgo.integration.hub.http.ConnectorHttpClient;
import com.medsetgo.integration.hub.http.HttpCall;
import com.medsetgo.integration.hub.http.HttpResult;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.model.PaginationType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Calls an inbound endpoint the way it is configured: once per fan-out parent,
 * page after page, checking each response for errors the system reports inside
 * an HTTP 200 (a BAPI RETURN table), and handing each page's records on.
 */
@Component
public class EndpointExecutor {

    private final ConnectorHttpClient http;
    private final ObjectMapper mapper;

    public EndpointExecutor(ConnectorHttpClient http, ObjectMapper mapper) {
        this.http = http;
        this.mapper = mapper;
    }

    public record Page(HttpResult http, JsonNode json, List<JsonNode> records, int rawCount, JsonNode context) {
    }

    public interface PageConsumer {
        void accept(Page page);
    }

    /**
     * @param contexts fan-out parents; a single {@code null} for a plain endpoint
     * @param maxPagesOverride stop after this many pages in total (0 = the endpoint's own limit)
     * @return warnings, e.g. the page limit was hit
     */
    public List<String> fetch(IntegrationConnection connection, IntegrationEndpoint endpoint, List<JsonNode> contexts,
                              int maxPagesOverride, PageConsumer consumer) {
        if (connection.getBaseUrl() == null || connection.getBaseUrl().isBlank()) {
            throw new ApiErrors.BadRequest("Connection '%s' has no base URL".formatted(connection.getName()));
        }
        List<String> warnings = new ArrayList<>();
        ConnectorHttpClient.Session session = http.open(connection);
        int totalPages = 0;
        for (JsonNode context : contexts) {
            int position = endpoint.getPageStart();
            String nextUrl = null;
            int pages = 0;
            while (true) {
                HttpCall call = buildCall(endpoint, context, position, nextUrl);
                HttpResult result = session.execute(call);
                JsonNode json = requireJson(result);
                checkForErrors(endpoint, json, result);

                List<JsonNode> all = JsonPaths.records(json, endpoint.getRecordsPath());
                List<JsonNode> kept = filter(endpoint, all);
                consumer.accept(new Page(result, json, kept, all.size(), context));
                pages++;
                totalPages++;

                if (maxPagesOverride > 0 && totalPages >= maxPagesOverride) return warnings;
                if (pages >= Math.max(1, endpoint.getMaxPages())) {
                    if (endpoint.getPaginationType() != PaginationType.NONE) {
                        warnings.add("Stopped after the page limit of %d; raise Max pages if there is more data".formatted(endpoint.getMaxPages()));
                    }
                    break;
                }

                PaginationType type = endpoint.getPaginationType() == null ? PaginationType.NONE : endpoint.getPaginationType();
                if (type == PaginationType.NONE) break;
                if (type == PaginationType.NEXT_LINK) {
                    String link = JsonPaths.asText(JsonPaths.read(json, endpoint.getNextLinkPath()));
                    if (link == null || link.isBlank()) break;
                    nextUrl = absolutise(connection.getBaseUrl(), result.url(), link);
                    continue;
                }
                if (all.size() < Math.max(1, endpoint.getPageSize())) break;
                position += type == PaginationType.OFFSET ? endpoint.getPageSize() : 1;
            }
        }
        return warnings;
    }

    HttpCall buildCall(IntegrationEndpoint endpoint, JsonNode context, int position, String nextUrl) {
        if (nextUrl != null) {
            return new HttpCall(endpoint.getMethod(), nextUrl, null, render(endpoint.getHeadersJson(), scope(context, position, endpoint)), null);
        }
        TemplateEngine.Scope scope = scope(context, position, endpoint);
        Map<String, String> query = render(endpoint.getQueryParamsJson(), scope);
        PaginationType type = endpoint.getPaginationType() == null ? PaginationType.NONE : endpoint.getPaginationType();
        if (type == PaginationType.OFFSET || type == PaginationType.PAGE) {
            if (notBlank(endpoint.getPageParam())) query.put(endpoint.getPageParam(), String.valueOf(position));
            if (notBlank(endpoint.getPageSizeParam())) query.put(endpoint.getPageSizeParam(), String.valueOf(endpoint.getPageSize()));
        }
        String body = null;
        if (notBlank(endpoint.getRequestBodyTemplate()) && !"GET".equalsIgnoreCase(endpoint.getMethod())) {
            body = TemplateEngine.renderJson(parse(endpoint.getRequestBodyTemplate(), "request body template"), scope).toString();
        }
        return new HttpCall(endpoint.getMethod(), TemplateEngine.renderString(endpoint.getPath(), scope), query,
                render(endpoint.getHeadersJson(), scope), body);
    }

    /** Placeholders see the fan-out parent's fields directly, plus $page.offset / $page.size / $page.number. */
    private TemplateEngine.Scope scope(JsonNode context, int position, IntegrationEndpoint endpoint) {
        ObjectNode current = context != null && context.isObject() ? ((ObjectNode) context).deepCopy() : mapper.createObjectNode();
        ObjectNode page = current.putObject("$page");
        page.put("offset", position);
        page.put("number", position);
        page.put("size", endpoint.getPageSize());
        return new TemplateEngine.Scope(current, current, context);
    }

    Map<String, String> render(String jsonObject, TemplateEngine.Scope scope) {
        Map<String, String> out = new LinkedHashMap<>();
        if (!notBlank(jsonObject)) return out;
        Map<String, String> raw;
        try {
            raw = mapper.readValue(jsonObject, new TypeReference<Map<String, String>>() {});
        } catch (Exception e) {
            throw new ApiErrors.BadRequest("Expected a JSON object of strings but got: " + jsonObject);
        }
        raw.forEach((k, v) -> out.put(k, TemplateEngine.renderString(v, scope)));
        return out;
    }

    JsonNode requireJson(HttpResult result) {
        if (!result.ok()) {
            throw new ApiErrors.Upstream("%s %s returned HTTP %d: %s".formatted(result.method(), result.url(), result.status(),
                    result.bodySnippet(300)));
        }
        if (result.body() == null || result.body().isBlank()) return mapper.createObjectNode();
        try {
            return mapper.readTree(result.body());
        } catch (Exception e) {
            throw new ApiErrors.Upstream("%s returned a body that is not JSON (Content-Type %s): %s"
                    .formatted(result.url(), result.header("Content-Type"), result.bodySnippet(200)));
        }
    }

    /** Errors inside a 200: SAP's RETURN table, an "errors" array, a status flag. */
    public static List<String> detectErrors(IntegrationEndpoint endpoint, JsonNode json) {
        List<String> messages = new ArrayList<>();
        if (!notBlank(endpoint.getResponseErrorPath()) || !notBlank(endpoint.getResponseErrorValues())) return messages;
        Set<String> failing = Arrays.stream(endpoint.getResponseErrorValues().split(","))
                .map(String::trim).map(String::toUpperCase).collect(Collectors.toSet());
        List<JsonNode> nodes = new ArrayList<>();
        for (JsonNode n : JsonPaths.readAll(json, endpoint.getResponseErrorPath())) {
            if (n.isArray()) n.forEach(nodes::add);
            else nodes.add(n);
        }
        for (JsonNode n : nodes) {
            JsonNode flag = notBlank(endpoint.getResponseErrorField()) ? JsonPaths.read(n, endpoint.getResponseErrorField()) : n;
            String value = JsonPaths.asText(flag);
            if (value != null && failing.contains(value.trim().toUpperCase())) {
                String msg = notBlank(endpoint.getResponseErrorMessageField())
                        ? JsonPaths.asText(JsonPaths.read(n, endpoint.getResponseErrorMessageField()))
                        : n.toString();
                messages.add(msg == null || msg.isBlank() ? "error flag " + value : msg);
            }
        }
        return messages;
    }

    private void checkForErrors(IntegrationEndpoint endpoint, JsonNode json, HttpResult result) {
        List<String> errors = detectErrors(endpoint, json);
        if (!errors.isEmpty()) {
            throw new ApiErrors.Upstream("%s reported: %s".formatted(result.url(), String.join("; ", errors)));
        }
    }

    static List<JsonNode> filter(IntegrationEndpoint endpoint, List<JsonNode> records) {
        if (!notBlank(endpoint.getFilterPath()) || endpoint.getFilterValue() == null) return records;
        Set<String> allowed = Arrays.stream(endpoint.getFilterValue().split(",")).map(String::trim).collect(Collectors.toSet());
        return records.stream()
                .filter(r -> allowed.contains(String.valueOf(JsonPaths.asText(JsonPaths.read(r, endpoint.getFilterPath())))))
                .toList();
    }

    private static String absolutise(String baseUrl, String lastUrl, String link) {
        if (link.startsWith("http://") || link.startsWith("https://")) return link;
        try {
            return java.net.URI.create(lastUrl).resolve(link).toString();
        } catch (Exception e) {
            return ConnectorHttpClient.buildUrl(baseUrl, link, Map.of());
        }
    }

    JsonNode parse(String json, String what) {
        try {
            return mapper.readTree(json);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new ApiErrors.BadRequest("The " + what + " is not valid JSON: " + e.getOriginalMessage());
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

}
