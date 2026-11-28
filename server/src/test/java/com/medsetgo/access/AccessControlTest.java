package com.medsetgo.access;

import com.fasterxml.jackson.databind.JsonNode;
import com.medsetgo.integration.hub.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** Roles and permissions over real HTTP: defaults, enforcement, customer self-administration and its guard rails. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "medsetgo.integration.scheduler.enabled=false")
class AccessControlTest {

    @LocalServerPort int port;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    Http http;
    String admin;

    @BeforeEach
    void setUp() {
        http = new Http(port);
        admin = http.login("admin", "admin123");
    }

    String newTenant() {
        String id = "acl-" + UUID.randomUUID().toString().substring(0, 6);
        http.post(admin, "/api/admin/tenants", Map.of("id", id, "name", "ACL " + id, "username", id + ".admin", "password", "secret1"))
                .expect(200);
        return id;
    }

    Map<String, String> roleIds(String token) {
        Map<String, String> out = new java.util.HashMap<>();
        http.get(token, "/api/team/roles").expect(200).json().forEach(r -> out.put(r.get("key").asText(), r.get("id").asText()));
        return out;
    }

    List<JsonNode> list(JsonNode n) {
        return StreamSupport.stream(n.spliterator(), false).toList();
    }

    @Test
    void everyCustomerEndpointDeclaresWhatItNeeds() {
        List<String> unguarded = new ArrayList<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : mappings.getHandlerMethods().entrySet()) {
            Set<String> paths = e.getKey().getPatternValues();
            boolean customerApi = paths.stream().anyMatch(p -> p.startsWith("/api/") && !p.startsWith("/api/admin")
                    && !p.equals("/api/auth/login") && !p.equals("/api/oauth/callback"));
            if (!customerApi) continue;
            HandlerMethod m = e.getValue();
            boolean declared = m.hasMethodAnnotation(RequiresPermission.class)
                    || AnnotatedElementUtils.hasAnnotation(m.getBeanType(), RequiresPermission.class);
            if (!declared) unguarded.add(paths + " -> " + m.getShortLogMessage());
        }
        assertThat(unguarded).as("customer APIs without @RequiresPermission").isEmpty();
    }

    @Test
    void newCustomersGetTheDefaultRolesAndAnAdministrator() {
        String tenant = newTenant();
        JsonNode roles = http.get(admin, "/api/admin/tenants/" + tenant + "/roles").expect(200).json();
        assertThat(list(roles)).extracting(r -> r.get("key").asText())
                .containsExactlyInAnyOrder("customer-admin", "sales-rep", "customer-service");
        String admin = http.login(tenant + ".admin", "secret1");
        JsonNode me = http.get(admin, "/api/me").expect(200).json();
        assertThat(me.get("roles").get(0).asText()).isEqualTo("Customer administrator");
        assertThat(me.get("permissions")).hasSize(Permission.values().length - 1);
        assertThat(me.get("permissions").toString()).as("administrators do not place bookings").doesNotContain("\"CASE_BOOK\"");
        assertThat(http.post(admin, "/api/bookings", Map.of()).status()).isEqualTo(403);
        assertThat(http.salesRep(admin, tenant + ".rep")).as("but still creates reps who do").isNotBlank();
    }

    @Test
    void theRepPlacesBookingsAndCustomerServiceProcessesTheReservations() {
        String rep = http.login("acme.rep", "acme123");
        String cs = http.login("acme.cs", "acme123");

        JsonNode booking = http.post(rep, "/api/bookings", Map.of("hospitalId", "100001", "surgeonId", "200001", "repId", "300001",
                "surgeryDate", LocalDate.now().plusDays(20).toString(), "patientName", "J. Doe",
                "items", List.of(Map.of("itemType", "KIT", "itemId", "900002", "quantity", 1)))).expect(200).json();
        String bookingId = booking.get("id").asText();
        String caseId = booking.at("/reservations/0/id").asText();

        // The rep sees bookings, never the reservations behind them.
        assertThat(http.get(rep, "/api/bookings").status()).isEqualTo(200);
        assertThat(http.get(rep, "/api/bookings/" + bookingId).status()).isEqualTo(200);
        assertThat(http.get(rep, "/api/cases").status()).isEqualTo(403);
        assertThat(http.get(rep, "/api/cases/" + caseId).status()).isEqualTo(403);
        Http.Response denied = http.post(rep, "/api/cases/" + caseId + "/reserve", null);
        assertThat(denied.status()).isEqualTo(403);
        assertThat(denied.json().get("message").asText()).contains("Allocate material");
        assertThat(http.get(rep, "/api/kits").status()).isEqualTo(403);
        assertThat(http.post(rep, "/api/cases/" + caseId + "/demo/advance-to", Map.of("status", "RESERVED")).status()).isEqualTo(403);
        assertThat(http.get(rep, "/api/team/users").status()).isEqualTo(403);

        // Customer service sees both, and works every step of a reservation.
        assertThat(http.post(cs, "/api/bookings", Map.of()).status()).as("customer service does not book").isEqualTo(403);
        assertThat(http.get(cs, "/api/bookings").status()).isEqualTo(200);
        assertThat(http.get(cs, "/api/cases/" + caseId).status()).isEqualTo(200);
        assertThat(http.post(cs, "/api/cases/" + caseId + "/reserve", null).status()).isEqualTo(200);
        assertThat(http.post(cs, "/api/cases/" + caseId + "/set-build/start", null).status()).as("set build is not customer service work").isEqualTo(403);
        assertThat(http.get(cs, "/api/kits").status()).isEqualTo(200);
        assertThat(http.get(cs, "/api/pending-reservations").status()).isEqualTo(200);
        assertThat(http.get(cs, "/api/team/users").status()).isEqualTo(403);
        assertThat(http.get(cs, "/api/integration/bindings").status()).as("data sources are for administrators").isEqualTo(403);
        // Everyone signed in can read master data and the dashboard: booking screens need them.
        assertThat(http.get(rep, "/api/master/partners").status()).isEqualTo(200);
        assertThat(http.get(rep, "/api/dashboard").status()).isEqualTo(200);
    }

    @Test
    void aCustomerAdministratorRunsTheirOwnTeamAndChangesApplyImmediately() {
        String tenant = newTenant();
        String boss = http.login(tenant + ".admin", "secret1");
        JsonNode role = http.post(boss, "/api/team/roles", Map.of("name", "Logistics lead", "description", "Ships things",
                "permissions", List.of("CASE_VIEW", "KITS_VIEW"))).expect(200).json();
        assertThat(role.get("key").asText()).isEqualTo("logistics-lead");

        http.post(boss, "/api/team/users", Map.of("username", tenant + ".lead", "password", "secret1",
                "roleIds", List.of(role.get("id").asText()))).expect(200);
        String lead = http.login(tenant + ".lead", "secret1");
        assertThat(http.get(lead, "/api/kits").status()).isEqualTo(200);
        assertThat(http.get(lead, "/api/demands").status()).as("CASE_VIEW is enough to list demands").isEqualTo(200);
        assertThat(http.get(lead, "/api/pending-reservations").status()).isEqualTo(403);

        // Take KITS_VIEW away: the lead's open session loses it on the next request.
        http.put(boss, "/api/team/roles/" + role.get("id").asText(), Map.of("permissions", List.of("CASE_VIEW", "PENDING_VIEW"))).expect(200);
        assertThat(http.get(lead, "/api/kits").status()).isEqualTo(403);
        assertThat(http.get(lead, "/api/pending-reservations").status()).isEqualTo(200);

        // Disabling a user ends their session too.
        http.put(boss, "/api/team/users/" + tenant + ".lead", Map.of("active", false)).expect(200);
        assertThat(http.get(lead, "/api/cases").status()).isEqualTo(401);

        // Delete a role in use: refused; unused: fine.
        assertThat(http.delete(boss, "/api/team/roles/" + role.get("id").asText()).status()).isEqualTo(400);
        http.put(boss, "/api/team/users/" + tenant + ".lead", Map.of("roleIds", List.of(roleIds(boss).get("sales-rep")))).expect(200);
        http.delete(boss, "/api/team/roles/" + role.get("id").asText()).expect(200);
    }

    @Test
    void nobodyCanGrantWhatTheyDoNotHold() {
        String tenant = newTenant();
        String boss = http.login(tenant + ".admin", "secret1");
        Map<String, String> roles = roleIds(boss);
        // A team lead: may manage users, and holds exactly what a sales rep needs.
        JsonNode lead = http.post(boss, "/api/team/roles", Map.of("name", "Team lead",
                "permissions", List.of("USERS_MANAGE", "BOOKING_VIEW", "CASE_BOOK", "CASE_CANCEL"))).expect(200).json();
        http.post(boss, "/api/team/users", Map.of("username", tenant + ".tl", "password", "secret1",
                "roleIds", List.of(lead.get("id").asText()))).expect(200);
        String tl = http.login(tenant + ".tl", "secret1");

        http.post(tl, "/api/team/users", Map.of("username", tenant + ".rep", "password", "secret1",
                "roleIds", List.of(roles.get("sales-rep")))).expect(200);
        Http.Response escalate = http.post(tl, "/api/team/users", Map.of("username", tenant + ".x", "password", "secret1",
                "roleIds", List.of(roles.get("customer-admin"))));
        assertThat(escalate.status()).isEqualTo(403);
        assertThat(escalate.json().get("message").asText()).contains("cannot grant");
        assertThat(http.put(tl, "/api/team/users/" + tenant + ".rep", Map.of("roleIds", List.of(roles.get("customer-service")))).status())
                .isEqualTo(403);
        assertThat(http.put(tl, "/api/team/users/" + tenant + ".admin", Map.of("password", "hijacked")).status())
                .as("cannot take over a more powerful account").isEqualTo(403);
        assertThat(http.post(tl, "/api/team/roles", Map.of("name", "x", "permissions", List.of("CASE_VIEW"))).status())
                .as("no ROLES_MANAGE").isEqualTo(403);
        assertThat(http.put(tl, "/api/team/users/" + tenant + ".tl", Map.of("roleIds", List.of(roles.get("customer-admin")))).status())
                .isIn(400, 403);
    }

    @Test
    void aCustomerCannotLockItselfOut() {
        String tenant = newTenant();
        String boss = http.login(tenant + ".admin", "secret1");
        Map<String, String> roles = roleIds(boss);

        assertThat(http.put(boss, "/api/team/users/" + tenant + ".admin", Map.of("active", false)).json().get("message").asText())
                .contains("own account");
        assertThat(http.put(boss, "/api/team/roles/" + roles.get("customer-admin"), Map.of("permissions", List.of("CASE_VIEW")))
                .json().get("message").asText()).contains("locked");
        assertThat(http.delete(boss, "/api/team/roles/" + roles.get("customer-admin")).status()).isEqualTo(400);

        // Not even the platform admin can leave the customer with nobody to manage users.
        Http.Response orphan = http.put(admin, "/api/admin/tenants/" + tenant + "/users/" + tenant + ".admin",
                Map.of("roleIds", List.of(roles.get("sales-rep"))));
        assertThat(orphan.status()).isEqualTo(400);
        assertThat(orphan.json().get("message").asText()).contains("nobody at this customer able to manage users");
        assertThat(http.get(boss, "/api/team/users").status()).as("rolled back").isEqualTo(200);
    }

    @Test
    void defaultRolesCanBeTailoredAndReset() {
        String tenant = newTenant();
        String boss = http.login(tenant + ".admin", "secret1");
        String service = roleIds(boss).get("customer-service");
        JsonNode changed = http.put(boss, "/api/team/roles/" + service, Map.of("permissions", List.of("CASE_VIEW", "KITS_VIEW"))).expect(200).json();
        assertThat(changed.get("modified").asBoolean()).isTrue();
        JsonNode reset = http.post(boss, "/api/team/roles/" + service + "/reset", null).expect(200).json();
        assertThat(reset.get("modified").asBoolean()).isFalse();
        assertThat(reset.get("permissions")).hasSize(12);
        // Another customer's defaults are untouched by any of this.
        assertThat(list(http.get(admin, "/api/admin/tenants/acme/roles").json()))
                .filteredOn(r -> r.get("key").asText().equals("customer-service"))
                .allSatisfy(r -> assertThat(r.get("modified").asBoolean()).isFalse());
    }

    @Test
    void teamManagementIsScopedToTheCallersCustomer() {
        String acmeAdmin = http.login("acme.user", "acme123");
        String demoRole = list(http.get(admin, "/api/admin/tenants/demo/roles").json()).get(0).get("id").asText();
        assertThat(http.put(acmeAdmin, "/api/team/users/demo.user", Map.of("active", false)).status()).isEqualTo(404);
        assertThat(http.put(acmeAdmin, "/api/team/roles/" + demoRole, Map.of("name", "x")).status()).isEqualTo(404);
        assertThat(http.post(acmeAdmin, "/api/team/users", Map.of("username", "acme.sneaky", "password", "secret1",
                "roleIds", List.of(demoRole))).json().get("message").asText()).contains("Unknown role");
        assertThat(list(http.get(acmeAdmin, "/api/team/users").json())).extracting(u -> u.get("username").asText())
                .allMatch(u -> u.startsWith("acme."));
    }

    @Test
    void disablingACustomerEndsOpenSessions() {
        String tenant = newTenant();
        String boss = http.login(tenant + ".admin", "secret1");
        assertThat(http.get(boss, "/api/cases").status()).isEqualTo(200);
        http.put(admin, "/api/admin/tenants/" + tenant, Map.of("active", false)).expect(200);
        assertThat(http.get(boss, "/api/cases").status()).isEqualTo(401);
    }
}
