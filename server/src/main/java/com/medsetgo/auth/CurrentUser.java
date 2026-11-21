package com.medsetgo.auth;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * The signed-in user, for stamping the case timeline. Taken from the verified
 * token, never from the request body: the timeline is the traceability record,
 * so who did something cannot be something the client gets to say.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static String username() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        Object principal = attributes == null ? null
                : attributes.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        return principal instanceof Principal p ? p.username() : "system";
    }
}
