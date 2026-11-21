package com.medsetgo.integration.hub.http;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import org.springframework.stereotype.Component;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Opens a {@link Session} against one connection: a cookie jar (SAP's CSRF
 * token is bound to the session cookie), authentication on every call, and a
 * single retry when a cached OAuth token turns out to be stale.
 */
@Component
public class ConnectorHttpClient {

    private final OAuthService oauth;
    private final SecretCipher cipher;
    private final ObjectMapper mapper;

    public ConnectorHttpClient(OAuthService oauth, SecretCipher cipher, ObjectMapper mapper) {
        this.oauth = oauth;
        this.cipher = cipher;
        this.mapper = mapper;
    }

    public Session open(IntegrationConnection connection) {
        return new Session(connection);
    }

    public class Session {

        private final IntegrationConnection connection;
        private final HttpClient http;
        private String csrfToken;

        Session(IntegrationConnection connection) {
            this.connection = connection;
            this.http = HttpClient.newBuilder()
                    .cookieHandler(new CookieManager())
                    .connectTimeout(Duration.ofMillis(Math.max(1000, connection.getTimeoutMs())))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        }

        public HttpResult execute(HttpCall call) {
            boolean modifying = !call.method().equals("GET") && !call.method().equals("HEAD");
            if (modifying && connection.isCsrfFetch() && csrfToken == null) {
                fetchCsrfToken();
            }
            HttpResult result = send(call, modifying);
            if (result.status() == 401 && connection.getAuthType().isOAuth()) {
                oauth.invalidate(connection.getId());
                result = send(call, modifying);
            }
            if (result.status() == 403 && modifying && connection.isCsrfFetch()
                    && "required".equalsIgnoreCase(String.valueOf(result.header("x-csrf-token")))) {
                fetchCsrfToken();
                result = send(call, modifying);
            }
            return result;
        }

        private void fetchCsrfToken() {
            String path = connection.getCsrfFetchPath() == null ? "" : connection.getCsrfFetchPath();
            HttpCall fetch = new HttpCall("GET", path, null, Map.of("x-csrf-token", "Fetch"), null);
            HttpResult r = send(fetch, false);
            String token = r.header("x-csrf-token");
            if (token == null || token.isBlank() || token.equalsIgnoreCase("required")) {
                throw new ApiErrors.Upstream("CSRF token fetch failed (HTTP %d): the system did not return an x-csrf-token".formatted(r.status()));
            }
            csrfToken = token;
        }

        private HttpResult send(HttpCall call, boolean modifying) {
            // An absolute URL is a next-page link the server built; it already carries its query.
            boolean absolute = call.pathOrUrl() != null && call.pathOrUrl().matches("(?i)^https?://.*");
            Map<String, String> query = new LinkedHashMap<>(absolute ? Map.of() : json(connection.getDefaultQueryJson()));
            query.putAll(call.query());
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Accept", "application/json");
            headers.putAll(json(connection.getDefaultHeadersJson()));
            headers.putAll(call.headers());
            applyAuth(headers, query);
            if (modifying && csrfToken != null) headers.put("x-csrf-token", csrfToken);
            if (call.body() != null) headers.putIfAbsent("Content-Type", "application/json");

            String url = buildUrl(connection.getBaseUrl(), call.pathOrUrl(), query);
            HttpRequest.Builder builder;
            try {
                builder = HttpRequest.newBuilder(URI.create(url));
            } catch (IllegalArgumentException e) {
                throw new ApiErrors.BadRequest("Invalid URL: " + url);
            }
            builder.timeout(Duration.ofMillis(Math.max(1000, connection.getTimeoutMs())));
            headers.forEach((k, v) -> {
                if (v == null) return;
                try {
                    builder.header(k, v);
                } catch (IllegalArgumentException e) {
                    throw new ApiErrors.BadRequest("Header '" + k + "' cannot be set by a client");
                }
            });
            HttpRequest.BodyPublisher body = call.body() == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(call.body());
            builder.method(call.method(), body);

            long started = System.nanoTime();
            try {
                HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                return new HttpResult(call.method(), redact(url), response.statusCode(), response.headers().map(),
                        response.body(), (System.nanoTime() - started) / 1_000_000, call.body());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiErrors.Upstream("Interrupted calling " + redact(url));
            } catch (java.net.http.HttpTimeoutException e) {
                throw new ApiErrors.Upstream("Timed out after %d ms calling %s".formatted(connection.getTimeoutMs(), redact(url)));
            } catch (Exception e) {
                throw new ApiErrors.Upstream("Could not reach %s: %s".formatted(redact(url),
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
            }
        }

        private void applyAuth(Map<String, String> headers, Map<String, String> query) {
            switch (connection.getAuthType()) {
                case NONE -> { }
                case BASIC -> {
                    String pair = nz(connection.getUsername()) + ":" + nz(cipher.decrypt(connection.getPasswordEnc()));
                    headers.put("Authorization", "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8)));
                }
                case API_KEY -> {
                    String name = connection.getApiKeyName() == null || connection.getApiKeyName().isBlank()
                            ? "X-API-Key" : connection.getApiKeyName();
                    String value = nz(cipher.decrypt(connection.getApiKeyValueEnc()));
                    if ("QUERY".equalsIgnoreCase(connection.getApiKeyLocation())) query.put(name, value);
                    else headers.put(name, value);
                }
                case BEARER_TOKEN -> headers.put("Authorization", "Bearer " + nz(cipher.decrypt(connection.getBearerTokenEnc())));
                case OAUTH2_CLIENT_CREDENTIALS, OAUTH2_PASSWORD, OAUTH2_AUTHORIZATION_CODE ->
                        headers.put("Authorization", "Bearer " + oauth.accessToken(connection.getId()));
            }
        }

        /** Keep API keys passed as query parameters out of logs and run history. */
        private String redact(String url) {
            if (connection.getAuthType() != com.medsetgo.integration.hub.model.AuthType.API_KEY
                    || !"QUERY".equalsIgnoreCase(connection.getApiKeyLocation())) return url;
            String name = URLEncoder.encode(connection.getApiKeyName() == null ? "X-API-Key" : connection.getApiKeyName(), StandardCharsets.UTF_8);
            return url.replaceAll("([?&]" + java.util.regex.Pattern.quote(name) + "=)[^&]*", "$1***");
        }

        private Map<String, String> json(String text) {
            if (text == null || text.isBlank()) return Map.of();
            try {
                return mapper.readValue(text, new TypeReference<Map<String, String>>() {});
            } catch (Exception e) {
                throw new ApiErrors.BadRequest("Expected a JSON object of strings but got: " + text);
            }
        }
    }

    public static String buildUrl(String baseUrl, String pathOrUrl, Map<String, String> query) {
        String url;
        String path = pathOrUrl == null ? "" : pathOrUrl.trim();
        if (path.startsWith("http://") || path.startsWith("https://")) {
            url = path;
        } else {
            String base = baseUrl == null ? "" : baseUrl.trim();
            if (base.endsWith("/") && path.startsWith("/")) url = base + path.substring(1);
            else if (!base.endsWith("/") && !path.startsWith("/") && !path.isEmpty() && !path.startsWith("?")) url = base + "/" + path;
            else url = base + path;
        }
        if (query.isEmpty()) return url;
        String qs = query.entrySet().stream()
                .filter(e -> e.getValue() != null)
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        return url + (url.contains("?") ? "&" : "?") + qs;
    }

    private static String encode(String s) {
        // Keep OData's $ readable; it is legal in a query component.
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("%24", "$").replace("+", "%20");
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
