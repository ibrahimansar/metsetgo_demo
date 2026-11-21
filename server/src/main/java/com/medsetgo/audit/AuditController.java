package com.medsetgo.audit;

import com.medsetgo.access.Permission;
import com.medsetgo.access.RequiresPermission;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.Principal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Read-only audit access. The platform admin sees everything; a customer's
 * administrator sees their own customer's entries — including what MedsetGo
 * staff changed on their integration, because they should be able to.
 */
@RestController
public class AuditController {

    private final AuditService audit;

    public AuditController(AuditService audit) {
        this.audit = audit;
    }

    public record Catalog(List<String> categories, List<Map<String, String>> actions) {
    }

    private static Catalog catalog() {
        return new Catalog(Arrays.stream(AuditAction.values()).map(AuditAction::getCategory).distinct().toList(),
                Arrays.stream(AuditAction.values())
                        .map(a -> Map.of("value", a.name(), "label", a.getLabel(), "category", a.getCategory())).toList());
    }

    @GetMapping("/api/admin/audit/catalog")
    public Catalog adminCatalog() {
        return catalog();
    }

    @RequiresPermission({Permission.USERS_MANAGE, Permission.ROLES_MANAGE, Permission.SETTINGS_MANAGE})
    @GetMapping("/api/team/audit/catalog")
    public Catalog teamCatalog() {
        return catalog();
    }

    @GetMapping("/api/admin/audit")
    public List<AuditService.EntryView> admin(@RequestParam(required = false) String tenantId,
                                              @RequestParam(defaultValue = "false") boolean platformOnly,
                                              @RequestParam(required = false) String actor,
                                              @RequestParam(required = false) String category,
                                              @RequestParam(required = false) AuditAction action,
                                              @RequestParam(required = false) String q,
                                              @RequestParam(required = false) LocalDate from,
                                              @RequestParam(required = false) LocalDate to,
                                              @RequestParam(defaultValue = "200") int limit) {
        return audit.search(query(tenantId, platformOnly, actor, category, action, q, from, to, limit));
    }

    @GetMapping(value = "/api/admin/audit/export", produces = "text/csv")
    public ResponseEntity<String> adminExport(@RequestParam(required = false) String tenantId,
                                              @RequestParam(required = false) String category,
                                              @RequestParam(required = false) LocalDate from,
                                              @RequestParam(required = false) LocalDate to) {
        return csv(audit.search(query(tenantId, false, null, category, null, null, from, to, 2000)), tenantId);
    }

    @RequiresPermission({Permission.USERS_MANAGE, Permission.ROLES_MANAGE, Permission.SETTINGS_MANAGE})
    @GetMapping("/api/team/audit")
    public List<AuditService.EntryView> team(HttpServletRequest request,
                                             @RequestParam(required = false) String actor,
                                             @RequestParam(required = false) String category,
                                             @RequestParam(required = false) AuditAction action,
                                             @RequestParam(required = false) String q,
                                             @RequestParam(required = false) LocalDate from,
                                             @RequestParam(required = false) LocalDate to,
                                             @RequestParam(defaultValue = "200") int limit) {
        return audit.search(query(me(request).tenantId(), false, actor, category, action, q, from, to, limit));
    }

    @RequiresPermission({Permission.USERS_MANAGE, Permission.ROLES_MANAGE, Permission.SETTINGS_MANAGE})
    @GetMapping(value = "/api/team/audit/export", produces = "text/csv")
    public ResponseEntity<String> teamExport(HttpServletRequest request, @RequestParam(required = false) String category,
                                             @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        String tenant = me(request).tenantId();
        return csv(audit.search(query(tenant, false, null, category, null, null, from, to, 2000)), tenant);
    }

    private static Principal me(HttpServletRequest request) {
        return (Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE);
    }

    private static AuditService.Query query(String tenantId, boolean platformOnly, String actor, String category, AuditAction action,
                                            String q, LocalDate from, LocalDate to, int limit) {
        if (from != null && to != null && to.isBefore(from)) throw new ApiErrors.BadRequest("'to' is before 'from'");
        return new AuditService.Query(tenantId, platformOnly, actor, category, action, q,
                from == null ? null : from.atStartOfDay().toInstant(ZoneOffset.UTC),
                to == null ? null : to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC), limit);
    }

    private ResponseEntity<String> csv(List<AuditService.EntryView> rows, String tenant) {
        String name = "medsetgo-audit-%s-%s.csv".formatted(tenant == null ? "all" : tenant, LocalDate.now());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
                .body(audit.csv(rows));
    }
}
