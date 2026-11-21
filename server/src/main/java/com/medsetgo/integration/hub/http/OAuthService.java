package com.medsetgo.integration.hub.http;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.hub.model.AuthType;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import com.medsetgo.integration.hub.repo.ConnectionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Obtains and caches OAuth 2.0 access tokens per connection: client credentials,
 * resource-owner password, and authorization code with refresh. Tokens are
 * stored encrypted on the connection so a restart does not force re-consent.
 */
@Service
public class OAuthService {

    private static final Logger log = LoggerFactory.getLogger(OAuthService.class);
    private static final Duration EXPIRY_SKEW = Duration.ofSeconds(30);
    private static final Duration STATE_TTL = Duration.ofMinutes(10);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ConnectionRepository connections;
    private final SecretCipher cipher;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Map<String, PendingAuthorization> pending = new ConcurrentHashMap<>();

    private final com.medsetgo.audit.AuditService audit;

    public OAuthService(ConnectionRepository connections, SecretCipher cipher, ObjectMapper mapper,
                        com.medsetgo.audit.AuditService audit) {
        this.audit = audit;
        this.connections = connections;
        this.cipher = cipher;
        this.mapper = mapper;
    }

    record PendingAuthorization(String tenantId, String connectionId, String redirectUri, Instant expiresAt, String startedBy) {
    }

    public record TokenStatus(boolean hasAccessToken, boolean hasRefreshToken, Instant expiresAt, Instant obtainedAt) {
    }

    public record CallbackResult(boolean success, String message, String connectionName) {
    }

    /** A usable access token, from cache, by refresh, or by a fresh grant. */
    public synchronized String accessToken(String connectionId) {
        IntegrationConnection c = connections.findById(connectionId)
                .orElseThrow(() -> new ApiErrors.NotFound("Connection not found"));
        if (c.getAccessTokenEnc() != null
                && (c.getTokenExpiresAt() == null || c.getTokenExpiresAt().isAfter(Instant.now().plus(EXPIRY_SKEW)))) {
            return cipher.decrypt(c.getAccessTokenEnc());
        }
        if (c.getRefreshTokenEnc() != null) {
            try {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("grant_type", "refresh_token");
                params.put("refresh_token", cipher.decrypt(c.getRefreshTokenEnc()));
                return storeTokens(c, requestToken(c, params));
            } catch (RuntimeException e) {
                log.warn("Refresh failed for connection {}: {}", c.getName(), e.getMessage());
                if (c.getAuthType() == AuthType.OAUTH2_AUTHORIZATION_CODE) {
                    c.clearToken();
                    connections.save(c);
                    throw new ApiErrors.Upstream("The stored authorization expired and could not be refreshed. Re-authorize the connection.");
                }
            }
        }
        Map<String, String> params = new LinkedHashMap<>();
        switch (c.getAuthType()) {
            case OAUTH2_CLIENT_CREDENTIALS -> params.put("grant_type", "client_credentials");
            case OAUTH2_PASSWORD -> {
                params.put("grant_type", "password");
                params.put("username", nullToEmpty(c.getUsername()));
                params.put("password", nullToEmpty(cipher.decrypt(c.getPasswordEnc())));
            }
            case OAUTH2_AUTHORIZATION_CODE -> throw new ApiErrors.Upstream(
                    "This connection uses the authorization code flow and has not been authorized yet. Click Authorize.");
            default -> throw new IllegalStateException("Connection does not use OAuth");
        }
        if (notBlank(c.getScope())) params.put("scope", c.getScope());
        if (notBlank(c.getAudience())) params.put("audience", c.getAudience());
        return storeTokens(c, requestToken(c, params));
    }

    /** Forget the access token so the next call re-acquires it (kept refresh token is still used). */
    public synchronized void invalidate(String connectionId) {
        connections.findById(connectionId).ifPresent(c -> {
            c.setAccessTokenEnc(null);
            c.setTokenExpiresAt(null);
            connections.save(c);
        });
    }

    public TokenStatus status(IntegrationConnection c) {
        return new TokenStatus(c.getAccessTokenEnc() != null, c.getRefreshTokenEnc() != null,
                c.getTokenExpiresAt(), c.getTokenObtainedAt());
    }

    // ---------------------------------------------------------- authorization code

    public String authorizationUrl(IntegrationConnection c, String redirectBase) {
        if (c.getAuthType() != AuthType.OAUTH2_AUTHORIZATION_CODE) {
            throw new ApiErrors.BadRequest("Only authorization code connections need interactive consent");
        }
        if (!notBlank(c.getAuthorizeUrl()) || !notBlank(c.getClientId())) {
            throw new ApiErrors.BadRequest("Set the authorize URL and client id first");
        }
        String redirectUri = notBlank(c.getRedirectUri()) ? c.getRedirectUri() : callbackUri(redirectBase);
        byte[] raw = new byte[24];
        RANDOM.nextBytes(raw);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        pending.put(state, new PendingAuthorization(c.getTenantId(), c.getId(), redirectUri, Instant.now().plus(STATE_TTL),
                com.medsetgo.auth.CurrentUser.username()));

        Map<String, String> q = new LinkedHashMap<>();
        q.put("response_type", "code");
        q.put("client_id", c.getClientId());
        q.put("redirect_uri", redirectUri);
        if (notBlank(c.getScope())) q.put("scope", c.getScope());
        if (notBlank(c.getAudience())) q.put("audience", c.getAudience());
        q.put("state", state);
        String sep = c.getAuthorizeUrl().contains("?") ? "&" : "?";
        return c.getAuthorizeUrl() + sep + form(q);
    }

    public static String callbackUri(String redirectBase) {
        String base = redirectBase == null || redirectBase.isBlank() ? "http://localhost:8080" : redirectBase;
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base + "/api/oauth/callback";
    }

    public CallbackResult completeAuthorization(String code, String state, String error, String errorDescription) {
        PendingAuthorization auth = state == null ? null : pending.remove(state);
        if (auth == null || auth.expiresAt().isBefore(Instant.now())) {
            return new CallbackResult(false, "This authorization link is unknown or has expired. Start again from the admin console.", null);
        }
        IntegrationConnection c = connections.findById(auth.connectionId()).orElse(null);
        if (c == null) return new CallbackResult(false, "The connection no longer exists.", null);
        if (error != null) {
            return new CallbackResult(false, "The provider refused: " + error + (errorDescription == null ? "" : " — " + errorDescription), c.getName());
        }
        if (code == null || code.isBlank()) return new CallbackResult(false, "No authorization code was returned.", c.getName());
        try {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("grant_type", "authorization_code");
            params.put("code", code);
            params.put("redirect_uri", auth.redirectUri());
            storeTokens(c, requestToken(c, params));
            // The callback arrives without a session: credit the admin who opened the consent page.
            audit.recordAs(auth.startedBy(), c.getTenantId(), com.medsetgo.audit.AuditAction.OAUTH_AUTHORIZED,
                    com.medsetgo.audit.AuditService.Target.of("CONNECTION", c.getId(), c.getName()),
                    "Granted OAuth consent for %s".formatted(c.getName()));
            return new CallbackResult(true, "Authorized. Access token stored for " + c.getName() + ".", c.getName());
        } catch (RuntimeException e) {
            return new CallbackResult(false, "Token exchange failed: " + e.getMessage(), c.getName());
        }
    }

    // ------------------------------------------------------------------ token call

    JsonNode requestToken(IntegrationConnection c, Map<String, String> params) {
        if (!notBlank(c.getTokenUrl())) throw new ApiErrors.BadRequest("Token URL is not configured");
        Map<String, String> body = new LinkedHashMap<>(params);
        if (notBlank(c.getExtraTokenParamsJson())) {
            try {
                body.putAll(mapper.readValue(c.getExtraTokenParamsJson(), new TypeReference<Map<String, String>>() {}));
            } catch (Exception e) {
                throw new ApiErrors.BadRequest("Extra token parameters must be a JSON object of strings");
            }
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(c.getTokenUrl()))
                .timeout(Duration.ofMillis(Math.max(1000, c.getTimeoutMs())))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json");
        String secret = cipher.decrypt(c.getClientSecretEnc());
        if ("BASIC".equalsIgnoreCase(c.getClientAuthMethod())) {
            String basic = URLEncoder.encode(nullToEmpty(c.getClientId()), StandardCharsets.UTF_8) + ":"
                    + URLEncoder.encode(nullToEmpty(secret), StandardCharsets.UTF_8);
            request.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(basic.getBytes(StandardCharsets.UTF_8)));
        } else {
            body.put("client_id", nullToEmpty(c.getClientId()));
            if (secret != null) body.put("client_secret", secret);
        }
        try {
            HttpResponse<String> response = http.send(request.POST(HttpRequest.BodyPublishers.ofString(form(body))).build(),
                    HttpResponse.BodyHandlers.ofString());
            JsonNode json;
            try {
                json = mapper.readTree(response.body());
            } catch (Exception e) {
                throw new ApiErrors.Upstream("Token endpoint returned HTTP %d with a non-JSON body".formatted(response.statusCode()));
            }
            if (response.statusCode() >= 400 || !json.hasNonNull("access_token")) {
                String err = json.path("error").asText("HTTP " + response.statusCode());
                String desc = json.path("error_description").asText("");
                throw new ApiErrors.Upstream("Token request rejected: " + err + (desc.isEmpty() ? "" : " — " + desc));
            }
            return json;
        } catch (ApiErrors.Upstream | ApiErrors.BadRequest e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiErrors.Upstream("Interrupted while requesting a token");
        } catch (Exception e) {
            throw new ApiErrors.Upstream("Could not reach token endpoint " + c.getTokenUrl() + ": " + e.getMessage(), e);
        }
    }

    private String storeTokens(IntegrationConnection c, JsonNode json) {
        String access = json.get("access_token").asText();
        long expiresIn = json.path("expires_in").asLong(3600);
        c.setAccessTokenEnc(cipher.encrypt(access));
        c.setTokenExpiresAt(Instant.now().plusSeconds(expiresIn));
        c.setTokenObtainedAt(Instant.now());
        if (json.hasNonNull("refresh_token")) {
            c.setRefreshTokenEnc(cipher.encrypt(json.get("refresh_token").asText()));
        }
        connections.save(c);
        return access;
    }

    static String form(Map<String, String> params) {
        return params.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(nullToEmpty(e.getValue()), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
