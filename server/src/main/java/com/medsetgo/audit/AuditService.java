package com.medsetgo.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.Principal;
import jakarta.persistence.criteria.Predicate;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes and reads the audit log. The actor is always taken from the verified
 * session of the request making the change — never from anything the client
 * sends — and is "system" for work no person started (seeding, schedulers).
 */
@Service
public class AuditService {

    private final AuditRepository entries;
    private final ObjectMapper mapper;
    private final TransactionTemplate independent;

    public AuditService(AuditRepository entries, ObjectMapper mapper, PlatformTransactionManager txManager) {
        this.entries = entries;
        this.mapper = mapper;
        this.independent = new TransactionTemplate(txManager);
        this.independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public record Target(String type, String id, String label) {
        public static Target of(String type, String id, String label) {
            return new Target(type, id, label);
        }
    }

    /** Joins the caller's transaction: recorded if, and only if, the change commits. */
    public void record(String tenantId, AuditAction action, Target target, String summary, Changes changes) {
        entries.save(entry(tenantId, action, target, summary, changes, null));
    }

    public void record(String tenantId, AuditAction action, Target target, String summary) {
        record(tenantId, action, target, summary, Changes.start());
    }

    /** In the caller's transaction, for a known actor not yet on the request (a successful sign-in). */
    public void recordAs(String actor, String tenantId, AuditAction action, Target target, String summary) {
        entries.save(entry(tenantId, action, target, summary, Changes.start(), actor));
    }

    /**
     * Committed on its own, for events whose surrounding work is about to fail —
     * a failed sign-in throws, and the attempt must still be on record.
     */
    public void recordIndependently(String tenantId, AuditAction action, Target target, String summary, String actorOverride) {
        independent.executeWithoutResult(s -> entries.save(entry(tenantId, action, target, summary, Changes.start(), actorOverride)));
    }

    private AuditEntry entry(String tenantId, AuditAction action, Target target, String summary, Changes changes, String actorOverride) {
        HttpServletRequest request = currentRequest();
        Principal principal = request == null ? null : (Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE);
        String actor = actorOverride != null ? actorOverride : principal != null ? principal.username() : "system";
        String actorType = actorOverride != null ? "USER" : principal == null ? "SYSTEM" : principal.role().name();
        String json;
        try {
            json = changes == null || changes.isEmpty() ? null : mapper.writeValueAsString(changes.list());
        } catch (Exception e) {
            json = null;
        }
        return new AuditEntry(tenantId, actor, actorType, action,
                target == null ? null : target.type(), target == null ? null : target.id(), target == null ? null : target.label(),
                summary, json, request == null ? null : clientIp(request));
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) return forwarded.split(",")[0].trim();
        return request.getRemoteAddr();
    }

    // ------------------------------------------------------------------ reading

    public record Query(String tenantId, boolean platformOnly, String actor, String category, AuditAction action,
                        String q, Instant from, Instant to, int limit) {
    }

    public record EntryView(String id, String tenantId, String actor, String actorType, String action, String actionLabel,
                            String category, String targetType, String targetId, String targetLabel, String summary,
                            List<Changes.Change> changes, String ipAddress, Instant occurredAt) {
    }

    public List<EntryView> search(Query query) {
        Specification<AuditEntry> spec = (root, cq, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (query.tenantId() != null) p.add(cb.equal(root.get("tenantId"), query.tenantId()));
            if (query.platformOnly()) p.add(cb.isNull(root.get("tenantId")));
            if (query.actor() != null && !query.actor().isBlank()) p.add(cb.equal(root.get("actor"), query.actor().trim().toLowerCase()));
            if (query.action() != null) p.add(cb.equal(root.get("action"), query.action()));
            if (query.category() != null && !query.category().isBlank()) {
                List<AuditAction> inCategory = java.util.Arrays.stream(AuditAction.values())
                        .filter(a -> a.getCategory().equalsIgnoreCase(query.category())).toList();
                p.add(root.get("action").in(inCategory.isEmpty() ? List.of(AuditAction.SIGN_IN) : inCategory));
                if (inCategory.isEmpty()) p.add(cb.disjunction());
            }
            if (query.from() != null) p.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), query.from()));
            if (query.to() != null) p.add(cb.lessThan(root.get("occurredAt"), query.to()));
            if (query.q() != null && !query.q().isBlank()) {
                String like = "%" + query.q().trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("summary")), like), cb.like(cb.lower(root.get("targetLabel")), like),
                        cb.like(cb.lower(root.get("actor")), like), cb.like(cb.lower(root.get("changesJson")), like)));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        return entries.findAll(spec, PageRequest.of(0, Math.max(1, Math.min(query.limit(), 2000)), Sort.by(Sort.Direction.DESC, "occurredAt")))
                .stream().map(this::view).toList();
    }

    private EntryView view(AuditEntry e) {
        List<Changes.Change> changes = List.of();
        if (e.getChangesJson() != null) {
            try {
                changes = List.of(mapper.readValue(e.getChangesJson(), Changes.Change[].class));
            } catch (Exception ignored) {
                // A malformed entry still shows its summary.
            }
        }
        return new EntryView(e.getId(), e.getTenantId(), e.getActor(), e.getActorType(), e.getAction().name(), e.getAction().getLabel(),
                e.getAction().getCategory(), e.getTargetType(), e.getTargetId(), e.getTargetLabel(), e.getSummary(), changes,
                e.getIpAddress(), e.getOccurredAt());
    }

    /** RFC 4180 CSV for compliance exports. */
    public String csv(List<EntryView> rows) {
        StringBuilder out = new StringBuilder("time,customer,actor,actor_type,category,action,target_type,target,summary,changes,ip\n");
        for (EntryView r : rows) {
            String changes = r.changes().stream()
                    .map(c -> "%s: %s → %s".formatted(c.field(), c.from() == null ? "∅" : c.from(), c.to() == null ? "∅" : c.to()))
                    .reduce((a, b) -> a + "; " + b).orElse("");
            out.append(String.join(",", cell(r.occurredAt().toString()), cell(r.tenantId()), cell(r.actor()), cell(r.actorType()),
                    cell(r.category()), cell(r.actionLabel()), cell(r.targetType()), cell(r.targetLabel()), cell(r.summary()),
                    cell(changes), cell(r.ipAddress()))).append('\n');
        }
        return out.toString();
    }

    private static String cell(String s) {
        if (s == null) return "";
        // Neutralise spreadsheet formula injection, then quote.
        String safe = s.matches("^[=+\\-@].*") ? "'" + s : s;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
