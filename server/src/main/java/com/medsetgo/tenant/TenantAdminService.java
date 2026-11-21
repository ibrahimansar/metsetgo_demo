package com.medsetgo.tenant;

import com.medsetgo.access.AccessService;
import com.medsetgo.access.DefaultRole;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.auth.UserAccountRepository;
import com.medsetgo.integration.hub.adapter.ApiConnector;
import com.medsetgo.integration.hub.model.CapabilityBinding;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.repo.CapabilityBindingRepository;
import com.medsetgo.integration.hub.repo.ConnectionRepository;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import com.medsetgo.integration.hub.repo.SyncRunRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

/** Customers and their users, as the platform admin manages them. */
@Service
public class TenantAdminService {

    private static final Pattern TENANT_ID = Pattern.compile("[a-z][a-z0-9-]{1,30}");

    private final TenantRepository tenants;
    private final UserAccountRepository users;
    private final ConnectionRepository connections;
    private final EndpointRepository endpoints;
    private final CapabilityBindingRepository bindings;
    private final SyncRunRepository runs;
    private final AccessService access;
    private final com.medsetgo.audit.AuditService audit;

    public TenantAdminService(TenantRepository tenants, UserAccountRepository users, ConnectionRepository connections,
                              EndpointRepository endpoints, CapabilityBindingRepository bindings, SyncRunRepository runs,
                              AccessService access, com.medsetgo.audit.AuditService audit) {
        this.audit = audit;
        this.tenants = tenants;
        this.users = users;
        this.connections = connections;
        this.endpoints = endpoints;
        this.bindings = bindings;
        this.runs = runs;
        this.access = access;
    }

    public record TenantView(String id, String name, String industry, String contactEmail, boolean active, Instant createdAt,
                             long users, long connections, long endpoints, long capabilitiesOnApi,
                             Instant lastRunAt, String lastRunStatus) {
    }

    public record TenantRequest(String id, String name, String industry, String contactEmail, Boolean active,
                                String username, String displayName, String password) {
    }


    public List<TenantView> list() {
        return tenants.findAllByOrderByNameAsc().stream().map(this::view).toList();
    }

    public TenantView get(String id) {
        return view(require(id));
    }

    @Transactional
    public TenantView create(TenantRequest r) {
        String id = r.id() == null ? "" : r.id().trim().toLowerCase();
        if (!TENANT_ID.matcher(id).matches()) {
            throw new ApiErrors.BadRequest("Customer id must be 2–31 lowercase letters, digits or dashes, starting with a letter");
        }
        if (tenants.existsById(id)) throw new ApiErrors.BadRequest("Customer id '%s' is taken".formatted(id));
        if (blank(r.name())) throw new ApiErrors.BadRequest("Customer name is required");
        Tenant tenant = tenants.save(new Tenant(id, r.name().trim(), trim(r.industry()), trim(r.contactEmail())));
        audit.record(id, com.medsetgo.audit.AuditAction.CUSTOMER_CREATED,
                com.medsetgo.audit.AuditService.Target.of("CUSTOMER", id, tenant.getName()), "Created customer %s".formatted(tenant.getName()),
                com.medsetgo.audit.Changes.start().field("name", null, tenant.getName()).field("industry", null, tenant.getIndustry())
                        .field("contactEmail", null, tenant.getContactEmail()));
        access.provisionDefaults(id);
        if (!blank(r.username())) {
            // The first user is this customer's administrator, so it can run its own team from day one.
            access.createUser(null, id, new AccessService.UserRequest(r.username(), r.displayName(), r.password(), true,
                    List.of(access.defaultRole(id, DefaultRole.CUSTOMER_ADMIN).getId())));
        }
        return view(tenant);
    }

    @Transactional
    public TenantView update(String id, TenantRequest r) {
        Tenant t = require(id);
        String nameBefore = t.getName();
        String industryBefore = t.getIndustry();
        String emailBefore = t.getContactEmail();
        boolean activeBefore = t.isActive();
        if (r.name() != null) {
            if (r.name().isBlank()) throw new ApiErrors.BadRequest("Customer name is required");
            t.setName(r.name().trim());
        }
        if (r.industry() != null) t.setIndustry(trim(r.industry()));
        if (r.contactEmail() != null) t.setContactEmail(trim(r.contactEmail()));
        if (r.active() != null) t.setActive(r.active());
        tenants.save(t);
        com.medsetgo.audit.AuditService.Target target = com.medsetgo.audit.AuditService.Target.of("CUSTOMER", id, t.getName());
        if (activeBefore != t.isActive()) {
            audit.record(id, t.isActive() ? com.medsetgo.audit.AuditAction.CUSTOMER_ENABLED : com.medsetgo.audit.AuditAction.CUSTOMER_DISABLED,
                    target, t.isActive() ? "Enabled the customer" : "Disabled the customer: its users can no longer sign in");
        }
        com.medsetgo.audit.Changes changes = com.medsetgo.audit.Changes.start().field("name", nameBefore, t.getName())
                .field("industry", industryBefore, t.getIndustry()).field("contactEmail", emailBefore, t.getContactEmail());
        if (!changes.isEmpty()) audit.record(id, com.medsetgo.audit.AuditAction.CUSTOMER_UPDATED, target, "Changed customer details", changes);
        return view(t);
    }

    private Tenant require(String id) {
        return tenants.findById(id).orElseThrow(() -> new ApiErrors.NotFound("Customer '%s' not found".formatted(id)));
    }

    private TenantView view(Tenant t) {
        List<SyncRun> last = runs.findByTenantIdOrderByStartedAtDesc(t.getId(), PageRequest.of(0, 1));
        long onApi = bindings.findByTenantId(t.getId()).stream()
                .map(CapabilityBinding::getConnectorId).filter(ApiConnector.ID::equals).count();
        return new TenantView(t.getId(), t.getName(), t.getIndustry(), t.getContactEmail(), t.isActive(), t.getCreatedAt(),
                users.countByTenantId(t.getId()), connections.countByTenantId(t.getId()), endpoints.countByTenantId(t.getId()),
                onApi, last.isEmpty() ? null : last.get(0).getStartedAt(), last.isEmpty() ? null : last.get(0).getStatus().name());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }
}
