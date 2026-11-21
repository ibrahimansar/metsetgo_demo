package com.medsetgo.auth;

import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Every /api call needs a bearer token. Admins may only reach /api/admin;
 * customers may reach everything else, scoped to their own tenant.
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String PRINCIPAL_ATTRIBUTE = "medsetgo.principal";

    private final AuthService auth;

    public AuthInterceptor(AuthService auth) {
        this.auth = auth;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        Principal principal = auth.authenticate(bearer(request))
                .orElseThrow(() -> new ApiErrors.Unauthorized("Sign in required"));

        boolean adminPath = request.getRequestURI().startsWith("/api/admin");
        if (adminPath && !principal.isAdmin()) {
            throw new ApiErrors.Forbidden("Administrator access required");
        }
        if (!adminPath && principal.isAdmin()) {
            throw new ApiErrors.Forbidden("Administrators manage customers from the admin console; sign in as a customer to use the app");
        }

        if (!principal.isAdmin()) {
            requirePermission(principal, handler);
        }

        request.setAttribute(PRINCIPAL_ATTRIBUTE, principal);
        if (!principal.isAdmin()) {
            TenantContext.set(principal.tenantId());
        }
        return true;
    }

    /** Customer APIs are deny-by-default: no declaration, no access. */
    private static void requirePermission(Principal principal, Object handler) {
        if (!(handler instanceof org.springframework.web.method.HandlerMethod method)) {
            throw new ApiErrors.Forbidden("Not available");
        }
        com.medsetgo.access.RequiresPermission declared = method.getMethodAnnotation(com.medsetgo.access.RequiresPermission.class);
        if (declared == null) {
            declared = org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(
                    method.getBeanType(), com.medsetgo.access.RequiresPermission.class);
        }
        if (declared == null) {
            throw new ApiErrors.Forbidden("Not available");
        }
        if (declared.value().length == 0) return;
        for (com.medsetgo.access.Permission p : declared.value()) {
            if (principal.can(p)) return;
        }
        throw new ApiErrors.Forbidden("Your role does not allow this. It needs: " + java.util.Arrays.stream(declared.value())
                .map(com.medsetgo.access.Permission::getLabel).collect(java.util.stream.Collectors.joining(" or ")));
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        TenantContext.clear();
    }

    public static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return header.substring(7).trim();
        }
        return null;
    }
}
