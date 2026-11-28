package com.medsetgo.integration.hub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** A thin JSON client for driving the real HTTP API the way the browser does. */
public class Http {

    public record Response(int status, JsonNode json, String body, HttpResponse<String> raw) {
        public Response expect(int expected) {
            if (status != expected) throw new AssertionError("Expected HTTP %d but got %d: %s".formatted(expected, status, body));
            return this;
        }
    }

    private final String base;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    public Http(int port) {
        this.base = "http://localhost:" + port;
    }

    public String base() {
        return base;
    }

    public String login(String username, String password) {
        return post(null, "/api/auth/login", "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password))
                .expect(200).json().get("token").asText();
    }

    /**
     * Signs in a sales rep of the administrator's customer, creating one on first use:
     * administrators do not place bookings themselves.
     */
    public String salesRep(String adminToken, String username) {
        com.fasterxml.jackson.databind.JsonNode roles = get(adminToken, "/api/team/roles").expect(200).json();
        String roleId = null;
        for (com.fasterxml.jackson.databind.JsonNode r : roles) {
            if (r.get("key").asText().equals("sales-rep")) roleId = r.get("id").asText();
        }
        Response created = post(adminToken, "/api/team/users", java.util.Map.of("username", username, "password", "secret1",
                "roleIds", java.util.List.of(roleId)));
        if (created.status() != 200 && created.status() != 409 && created.status() != 400) created.expect(200);
        return login(username, "secret1");
    }

    public Response get(String token, String path) {
        return send(token, "GET", path, null);
    }

    public Response post(String token, String path, Object body) {
        return send(token, "POST", path, body);
    }

    public Response put(String token, String path, Object body) {
        return send(token, "PUT", path, body);
    }

    public Response delete(String token, String path) {
        return send(token, "DELETE", path, null);
    }

    Response send(String token, String method, String path, Object body) {
        try {
            String payload = body == null ? null : body instanceof String s ? s : mapper.writeValueAsString(body);
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(path.startsWith("http") ? path : base + path))
                    .header("Content-Type", "application/json")
                    .method(method, payload == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(payload));
            if (token != null) b.header("Authorization", "Bearer " + token);
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode json = null;
            try {
                json = r.body() == null || r.body().isBlank() ? null : mapper.readTree(r.body());
            } catch (Exception ignored) {
                // HTML pages (OAuth) are read as text.
            }
            return new Response(r.statusCode(), json, r.body(), r);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    ObjectMapper mapper() {
        return mapper;
    }
}
