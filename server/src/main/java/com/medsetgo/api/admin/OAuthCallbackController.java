package com.medsetgo.api.admin;

import com.medsetgo.integration.hub.http.OAuthService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * Where the customer's identity provider sends the admin back after consent.
 * Public on purpose (the redirect carries no bearer token); the one-time state
 * parameter is what ties it to the admin who started it.
 */
@RestController
public class OAuthCallbackController {

    private final OAuthService oauth;

    public OAuthCallbackController(OAuthService oauth) {
        this.oauth = oauth;
    }

    @GetMapping(value = "/api/oauth/callback", produces = MediaType.TEXT_HTML_VALUE)
    public String callback(@RequestParam(required = false) String code,
                           @RequestParam(required = false) String state,
                           @RequestParam(required = false) String error,
                           @RequestParam(name = "error_description", required = false) String errorDescription) {
        OAuthService.CallbackResult result = oauth.completeAuthorization(code, state, error, errorDescription);
        String colour = result.success() ? "#15803d" : "#b91c1c";
        String title = result.success() ? "Connected" : "Authorization failed";
        String message = HtmlUtils.htmlEscape(result.message());
        return """
                <!doctype html><html><head><meta charset="utf-8"><title>%s</title>
                <style>body{font-family:-apple-system,Segoe UI,Roboto,sans-serif;background:#eef2f6;display:grid;place-items:center;height:100vh;margin:0}
                .card{background:#fff;border:1px solid #dde4ec;border-radius:10px;padding:28px 32px;max-width:420px;text-align:center}
                h1{font-size:18px;color:%s;margin:0 0 8px}p{color:#5d6b7d;font-size:14px}</style></head>
                <body><div class="card"><h1>%s</h1><p>%s</p><p>You can close this window.</p></div>
                <script>try{window.opener&&window.opener.postMessage({type:"medsetgo-oauth",success:%s},"*")}catch(e){}
                setTimeout(function(){window.close()},%d)</script></body></html>
                """.formatted(title, colour, title, message, result.success(), result.success() ? 1500 : 60000);
    }
}
