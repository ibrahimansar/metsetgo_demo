package com.medsetgo.config;

import com.medsetgo.access.AccessService;
import com.medsetgo.access.DefaultRole;
import com.medsetgo.auth.PasswordHasher;
import com.medsetgo.auth.Role;
import com.medsetgo.auth.UserAccount;
import com.medsetgo.auth.UserAccountRepository;
import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.model.KitInstance;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.KitInstanceRepository;
import com.medsetgo.domain.service.CaseService;
import com.medsetgo.domain.service.CaseService.ItemRequest;
import com.medsetgo.domain.service.MasterDataService;
import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.adapter.ApiConnector;
import com.medsetgo.integration.hub.model.AuthType;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.service.BindingService;
import com.medsetgo.integration.hub.service.Dtos;
import com.medsetgo.integration.hub.service.IntegrationAdminService;
import com.medsetgo.integration.hub.service.SyncService;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.tenant.Tenant;
import com.medsetgo.tenant.TenantContext;
import com.medsetgo.tenant.TenantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The platform as a demo opens it: one admin and three customers in three
 * different states of integration.
 *
 * <ul>
 *   <li><b>demo</b> — runs on the bundled fixtures, with a busy case board.</li>
 *   <li><b>acme</b> — fully wired to its (simulated) SAP through the BAPI preset
 *       and OAuth client credentials: synced, every capability on the API.</li>
 *   <li><b>zenith</b> — signed up, nothing configured: for setting up a REST
 *       integration from scratch in the admin console.</li>
 * </ul>
 */
@Component
@Order(1)
public class TenantSeeder implements ApplicationRunner {

    public static final String DEMO = "demo";
    public static final String ACME = "acme";
    public static final String ZENITH = "zenith";

    private static final Logger log = LoggerFactory.getLogger(TenantSeeder.class);

    private final TenantRepository tenants;
    private final UserAccountRepository users;
    private final IntegrationAdminService integrations;
    private final SyncService sync;
    private final BindingService bindings;
    private final KitInstanceRepository kits;
    private final CaseService cases;
    private final MasterDataService masterData;
    private final ApplicationContext context;
    private final AccessService access;
    private final com.medsetgo.currency.CurrencyService currency;
    private final com.medsetgo.booking.BookingService bookings;
    private final boolean simulatorEnabled;

    public TenantSeeder(TenantRepository tenants, UserAccountRepository users, IntegrationAdminService integrations,
                        SyncService sync, BindingService bindings, KitInstanceRepository kits, CaseService cases,
                        MasterDataService masterData, ApplicationContext context, AccessService access,
                        com.medsetgo.currency.CurrencyService currency, com.medsetgo.booking.BookingService bookings,
                        @Value("${medsetgo.simulator.enabled:true}") boolean simulatorEnabled) {
        this.tenants = tenants;
        this.users = users;
        this.integrations = integrations;
        this.sync = sync;
        this.bindings = bindings;
        this.kits = kits;
        this.cases = cases;
        this.masterData = masterData;
        this.context = context;
        this.access = access;
        this.currency = currency;
        this.bookings = bookings;
        this.simulatorEnabled = simulatorEnabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (tenants.count() > 0) return;

        user("admin", "Platform Administrator", "admin123", Role.ADMIN, null, null);

        tenant(DEMO, "Demo Medical Devices Pvt Ltd", "Orthopaedic implants · India", "ops@demo-medical.example");
        user("demo.user", "Priya Menon", "demo123", Role.CUSTOMER, DEMO, DefaultRole.CUSTOMER_ADMIN);
        user("demo.cs", "Ravi Kumar", "demo123", Role.CUSTOMER, DEMO, DefaultRole.CUSTOMER_SERVICE);
        user("demo.rep", "Karthik Nair", "demo123", Role.CUSTOMER, DEMO, DefaultRole.SALES_REP, "REP-01");

        tenant(ACME, "Acme Orthopaedics GmbH", "Spine and knee implants · Germany (SAP ECC)", "it@acme-ortho.example");
        user("acme.user", "Katrin Vogel", "acme123", Role.CUSTOMER, ACME, DefaultRole.CUSTOMER_ADMIN);
        user("acme.rep", "Markus Schneider", "acme123", Role.CUSTOMER, ACME, DefaultRole.SALES_REP, "300001");
        user("acme.cs", "Lukas Becker", "acme123", Role.CUSTOMER, ACME, DefaultRole.CUSTOMER_SERVICE);

        tenant(ZENITH, "Zenith Surgical Inc.", "Hip and shoulder · USA (in-house REST API)", "platform@zenith-surgical.example");
        user("zenith.user", "Jordan Ellis", "zenith123", Role.CUSTOMER, ZENITH, DefaultRole.CUSTOMER_ADMIN);

        currency.seed(DEMO, "INR", "en-IN", Map.of());
        // Acme bills in euros from an SAP price list in euros; a US-dollar rate for the odd import.
        currency.seed(ACME, "EUR", "de-DE", Map.of("USD", new java.math.BigDecimal("0.92")));
        // Zenith bills in dollars; until it is integrated it runs on the rupee demo price list.
        currency.seed(ZENITH, "USD", "en-US", Map.of("INR", new java.math.BigDecimal("0.012"), "EUR", new java.math.BigDecimal("1.08")));

        Integer port = serverPort();
        if (simulatorEnabled && port != null) {
            try {
                wireAcme(port);
            } catch (RuntimeException e) {
                log.warn("Could not wire Acme to the SAP simulator: {}", e.getMessage());
            }
        } else {
            log.info("No web server or simulator: Acme's SAP integration is not seeded");
        }
    }

    private void wireAcme(int port) {
        String sim = "http://localhost:" + port + "/sim";
        integrations.applyPreset(ACME, new Dtos.PresetRequest("sap-bapi", "Acme SAP ECC (PRD 100)", sim + "/sap",
                AuthType.OAUTH2_CLIENT_CREDENTIALS, null, null, null, null, sim + "/oauth/token", null,
                "medsetgo-acme", "acme-secret-2026", "API_BAPI"));
        List<SyncRun> runs = sync.syncAll(ACME, SyncRun.Trigger.SEED);
        runs.forEach(r -> log.info("Acme seed sync {}: {} — {}", r.getEndpointName(), r.getStatus(), r.getMessage()));
        for (Capability capability : Capability.values()) {
            try {
                bindings.bind(ACME, capability, ApiConnector.ID);
            } catch (RuntimeException e) {
                log.warn("Acme {} stays on fixtures: {}", capability, e.getMessage());
            }
        }
        TenantContext.runAs(ACME, this::seedAcmeOperations);
    }

    /** A few trays and cases, driven through the real services — the dispatch posts a goods issue into "SAP". */
    private void seedAcmeOperations() {
        List<KitInstance> instances = new ArrayList<>();
        for (KitTemplate template : masterData.kitTemplates()) {
            for (int i = 1; i <= 3; i++) {
                instances.add(new KitInstance("%s-%03d".formatted(template.id(), i), template.id(), template.name(),
                        i == 3 ? "Plant 1100 Hamburg" : "Plant 1000 Berlin", template.turnaroundDays()));
            }
        }
        kits.saveAll(instances);

        LocalDate today = LocalDate.now();
        String actor = "seed";
        SurgicalCase dispatched = booking("100001", "200001", "300001", "H. Becker",
                List.of(new ItemRequest(CaseItemType.KIT, "900001", 1)), today.plusDays(2), "L4-L5").get(0);
        cases.reserve(dispatched.getId(), actor);
        cases.startSetBuild(dispatched.getId(), actor);
        cases.autoPick(dispatched.getId());
        cases.completeSetBuild(dispatched.getId(), actor);
        cases.dispatch(dispatched.getId(), actor);

        SurgicalCase reserved = booking("100002", "200002", "300002", "G. Schulz",
                List.of(new ItemRequest(CaseItemType.KIT, "900003", 1)), today.plusDays(6), "Right knee").get(0);
        cases.reserve(reserved.getId(), actor);

        booking("100003", "200003", "300002", "E. Wagner",
                List.of(new ItemRequest(CaseItemType.KIT, "900002", 1), new ItemRequest(CaseItemType.MATERIAL, "300205", 4)),
                today.plusDays(10), null);
        log.info("Acme seeded: {} trays, 3 bookings", instances.size());
    }


    /** Places a real booking (one reservation per item) and hands back its reservations. */
    private List<SurgicalCase> booking(String hospital, String surgeon, String rep, String patient,
                                       List<ItemRequest> items, LocalDate surgery, String reference) {
        com.medsetgo.booking.BookingService.BookingView v = bookings.create(new com.medsetgo.booking.BookingService.BookingRequest(
                hospital, surgeon, rep, patient, null, reference, surgery, null,
                items.stream().map(i -> new com.medsetgo.booking.BookingService.Line(i.itemType(), i.itemId(), i.quantity())).toList()),
                "seed");
        return v.reservations().stream().map(l -> cases.require(l.id())).toList();
    }

    private Integer serverPort() {
        if (context instanceof WebServerApplicationContext web && web.getWebServer() != null) {
            int port = web.getWebServer().getPort();
            return port > 0 ? port : null;
        }
        return null;
    }

    private void tenant(String id, String name, String industry, String email) {
        tenants.save(new Tenant(id, name, industry, email));
        access.provisionDefaults(id);
    }

    private void user(String username, String name, String password, Role role, String tenantId, DefaultRole defaultRole) {
        user(username, name, password, role, tenantId, defaultRole, null);
    }

    private void user(String username, String name, String password, Role role, String tenantId, DefaultRole defaultRole,
                      String repPartnerId) {
        UserAccount account = new UserAccount(username, name, PasswordHasher.hash(password), role, tenantId);
        account.setEmail(username + "@" + (tenantId == null ? "medsetgo" : tenantId) + ".example");
        account.setPartnerId(repPartnerId);
        if (defaultRole != null) account.setRoleIds(List.of(access.defaultRole(tenantId, defaultRole).getId()));
        users.save(account);
    }
}
