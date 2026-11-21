package com.medsetgo.simulator;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * A minimal OAuth 2.0 authorization server, like the one in front of SAP BTP
 * or Azure AD: client credentials, password, authorization code and refresh.
 */
@RestController
@RequestMapping("/sim/oauth")
@ConditionalOnProperty(name = "medsetgo.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimOAuthController {

    private final SimState state;

    public SimOAuthController(SimState state) {
        this.state = state;
    }

    @PostMapping(value = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<ObjectNode> token(@RequestParam Map<String, String> form,
                                            @RequestHeader(value = "Authorization", required = false) String authorization) {
        state.tokenRequests.incrementAndGet();
        String clientId = form.get("client_id");
        String clientSecret = form.get("client_secret");
        if (authorization != null && authorization.startsWith("Basic ")) {
            String decoded = new String(Base64.getDecoder().decode(authorization.substring(6)), StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            clientId = java.net.URLDecoder.decode(decoded.substring(0, colon), StandardCharsets.UTF_8);
            clientSecret = java.net.URLDecoder.decode(decoded.substring(colon + 1), StandardCharsets.UTF_8);
        }
        if (!SimState.CLIENT_ID.equals(clientId) || !SimState.CLIENT_SECRET.equals(clientSecret)) {
            return error(HttpStatus.UNAUTHORIZED, "invalid_client", "Client authentication failed");
        }
        String grant = form.getOrDefault("grant_type", "");
        switch (grant) {
            case "client_credentials" -> { }
            case "password" -> {
                if (!SimState.SAP_USER.equals(form.get("username")) || !SimState.SAP_PASSWORD.equals(form.get("password"))) {
                    return error(HttpStatus.BAD_REQUEST, "invalid_grant", "Bad resource owner credentials");
                }
            }
            case "authorization_code" -> {
                String redirect = state.authCodes.remove(String.valueOf(form.get("code")));
                if (redirect == null) return error(HttpStatus.BAD_REQUEST, "invalid_grant", "Unknown or used authorization code");
                if (!redirect.equals(form.get("redirect_uri"))) {
                    return error(HttpStatus.BAD_REQUEST, "invalid_grant", "redirect_uri does not match the authorization request");
                }
            }
            case "refresh_token" -> {
                if (state.refreshTokens.remove(String.valueOf(form.get("refresh_token"))) == null) {
                    return error(HttpStatus.BAD_REQUEST, "invalid_grant", "Unknown refresh token");
                }
            }
            default -> {
                return error(HttpStatus.BAD_REQUEST, "unsupported_grant_type", grant);
            }
        }
        ObjectNode body = state.mapper().createObjectNode();
        body.put("access_token", state.issueAccessToken());
        body.put("token_type", "Bearer");
        body.put("expires_in", state.tokenTtlSeconds());
        body.put("scope", form.getOrDefault("scope", "API_BAPI"));
        if (!grant.equals("client_credentials")) {
            String refresh = SimState.random();
            state.refreshTokens.put(refresh, clientId);
            body.put("refresh_token", refresh);
        }
        return ResponseEntity.ok(body);
    }

    private ResponseEntity<ObjectNode> error(HttpStatus status, String error, String description) {
        ObjectNode body = state.mapper().createObjectNode();
        body.put("error", error);
        body.put("error_description", description);
        return ResponseEntity.status(status).body(body);
    }

    /** The consent screen an admin sees in the popup. */
    @GetMapping(value = "/authorize", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> authorize(@RequestParam("client_id") String clientId,
                                            @RequestParam("redirect_uri") String redirectUri,
                                            @RequestParam(required = false) String state,
                                            @RequestParam(required = false) String scope) {
        if (!SimState.CLIENT_ID.equals(clientId)) {
            return ResponseEntity.badRequest().body("<p>Unknown client " + HtmlUtils.htmlEscape(clientId) + "</p>");
        }
        String approve = UriComponentsBuilder.fromPath("/sim/oauth/decision")
                .queryParam("approve", "true").queryParam("redirect_uri", redirectUri).queryParam("state", state)
                .encode().build().toUriString();
        String deny = UriComponentsBuilder.fromPath("/sim/oauth/decision")
                .queryParam("approve", "false").queryParam("redirect_uri", redirectUri).queryParam("state", state)
                .encode().build().toUriString();
        return ResponseEntity.ok("""
                <!doctype html><html><head><meta charset="utf-8"><title>Acme SAP — Sign in</title>
                <style>body{font-family:-apple-system,Segoe UI,sans-serif;background:#0a3d62;display:grid;place-items:center;height:100vh;margin:0}
                .c{background:#fff;border-radius:8px;padding:28px;width:360px}h1{font-size:17px;margin:0 0 4px}
                p{color:#555;font-size:13px}a{display:inline-block;padding:9px 16px;border-radius:6px;text-decoration:none;font-size:14px;margin-right:8px}
                .ok{background:#0a6ed1;color:#fff}.no{border:1px solid #ccc;color:#333}</style></head>
                <body><div class="c"><h1>Acme Orthopaedics · SAP Identity (simulated)</h1>
                <p><b>MedsetGo</b> (client %s) requests access to: <code>%s</code></p>
                <p>Signed in as SAPUSER.</p>
                <a class="ok" id="approve" href="%s">Allow</a><a class="no" id="deny" href="%s">Deny</a></div></body></html>
                """.formatted(HtmlUtils.htmlEscape(clientId), HtmlUtils.htmlEscape(scope == null ? "API_BAPI" : scope),
                HtmlUtils.htmlEscape(approve), HtmlUtils.htmlEscape(deny)));
    }

    @GetMapping("/decision")
    public ResponseEntity<Void> decision(@RequestParam boolean approve, @RequestParam("redirect_uri") String redirectUri,
                                         @RequestParam(required = false) String state) {
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(redirectUri);
        if (approve) {
            String code = SimState.random();
            state_().authCodes.put(code, redirectUri);
            target.queryParam("code", code);
        } else {
            target.queryParam("error", "access_denied").queryParam("error_description", "The user denied access");
        }
        if (state != null) target.queryParam("state", state);
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target.encode().build().toUriString())).build();
    }

    private SimState state_() {
        return state;
    }
}
