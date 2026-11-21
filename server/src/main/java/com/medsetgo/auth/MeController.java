package com.medsetgo.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposed twice so each audience can ask who it is without crossing the admin/customer line. */
@com.medsetgo.access.RequiresPermission
@RestController
public class MeController {

    @GetMapping({"/api/me", "/api/admin/me"})
    public Principal me(HttpServletRequest request) {
        return (Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE);
    }
}
