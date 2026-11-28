package com.medsetgo.integration.hub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medsetgo.simulator.SimState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The integration hub end to end, over real HTTP: an admin configures a
 * customer's system in the admin API, the engine talks to the simulated SAP
 * and REST systems, and the customer's own app then runs on that data.
 *
 * Every test creates its own customer so tests do not depend on each other.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "medsetgo.integration.scheduler.enabled=false")
class IntegrationHubTest {

    @LocalServerPort int port;
    @Autowired SimState sim;

    Http http;
    String admin;

    @BeforeEach
    void setUp() {
        http = new Http(port);
        admin = http.login("admin", "admin123");
    }

    // ------------------------------------------------------------------ helpers

    /** A fresh customer with one user; returns the tenant id. Password is always "secret1". */
    String newTenant(String prefix) {
        String id = prefix + "-" + UUID.randomUUID().toString().substring(0, 6);
        http.post(admin, "/api/admin/tenants", Map.of("id", id, "name", "Test " + id,
                "username", id + ".user", "password", "secret1")).expect(200);
        return id;
    }

    String sim() {
        return http.base() + "/sim";
    }

    JsonNode sapPreset(String tenant, String authType, Map<String, String> extra) {
        Map<String, Object> body = new HashMap<>(Map.of("presetId", "sap-bapi", "name", "SAP", "baseUrl", sim() + "/sap",
                "authType", authType));
        body.putAll(extra);
        return http.post(admin, "/api/admin/tenants/" + tenant + "/connections/from-preset", body).expect(200).json();
    }

    JsonNode clientCredentialsSap(String tenant) {
        return sapPreset(tenant, "OAUTH2_CLIENT_CREDENTIALS", Map.of("tokenUrl", sim() + "/oauth/token",
                "clientId", SimState.CLIENT_ID, "clientSecret", SimState.CLIENT_SECRET));
    }

    Map<String, JsonNode> endpointsByEntity(String tenant) {
        Map<String, JsonNode> out = new HashMap<>();
        http.get(admin, "/api/admin/tenants/" + tenant + "/endpoints").expect(200).json()
                .forEach(e -> out.put(e.get("entity").asText(), e));
        return out;
    }

    List<JsonNode> list(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).toList();
    }

    JsonNode syncAll(String tenant) {
        return http.post(admin, "/api/admin/tenants/" + tenant + "/sync-all", null).expect(200).json();
    }

    void bindAllToApi(String tenant) {
        for (String cap : List.of("MATERIAL_CATALOG", "PARTNER", "STOCK", "GOODS_MOVEMENT", "BILLING")) {
            http.put(admin, "/api/admin/tenants/" + tenant + "/bindings/" + cap, Map.of("connectorId", "api")).expect(200);
        }
    }

    // ===================================================================== tests

    @Nested
    class SeededAcme {

        @Test
        void acmeRunsEntirelyOnItsSapData() {
            String user = http.login("acme.user", "acme123");
            JsonNode bindings = http.get(user, "/api/integration/bindings").expect(200).json();
            assertThat(list(bindings)).allSatisfy(b -> assertThat(b.get("activeConnector").asText()).isEqualTo("api"));

            JsonNode kits = http.get(user, "/api/master/kit-templates").expect(200).json();
            assertThat(list(kits)).extracting(k -> k.get("id").asText()).containsExactlyInAnyOrder("900001", "900002", "900003");
            JsonNode lumbar = list(kits).stream().filter(k -> k.get("id").asText().equals("900001")).findFirst().orElseThrow();
            assertThat(lumbar.get("specialty").asText()).isEqualTo("SPINE");
            assertThat(lumbar.get("bom")).hasSize(7);
            assertThat(list(lumbar.get("bom"))).anySatisfy(l -> {
                assertThat(l.get("materialId").asText()).isEqualTo("300201");
                assertThat(l.get("quantity").asInt()).isEqualTo(8);
                assertThat(l.get("type").asText()).as("type comes from the material master").isEqualTo("IMPLANT");
            });

            JsonNode hospitals = http.get(user, "/api/master/partners?type=HOSPITAL").expect(200).json();
            assertThat(list(hospitals)).extracting(h -> h.get("name").asText()).contains("Charité Universitätsmedizin Berlin");

            // The seeded dispatch posted a real goods issue into "SAP", padded the way SAP wants it.
            assertThat(sim.received).anySatisfy(r -> {
                assertThat(r.get("operation").asText()).isEqualTo("BAPI_GOODSMVT_CREATE");
                assertThat(r.at("/request/GOODSMVT_ITEM/0/MATERIAL").asText()).hasSize(18).startsWith("000000");
                assertThat(r.at("/request/GOODSMVT_ITEM/0/MOVE_TYPE").asText()).isEqualTo("601");
                assertThat(r.at("/request/GOODSMVT_ITEM/0/CUSTOMER").asText()).isEqualTo("0000100001");
            });
        }

        @Test
        void theBadSapMaterialWasRejectedNotMirrored() {
            JsonNode runs = http.get(admin, "/api/admin/tenants/acme/runs?limit=100").expect(200).json();
            JsonNode materials = list(runs).stream().filter(r -> r.get("entity").asText().equals("MATERIAL")).findFirst().orElseThrow();
            assertThat(materials.get("status").asText()).isEqualTo("PARTIAL");
            assertThat(materials.get("failed").asInt()).isEqualTo(1);
            assertThat(materials.get("errorsJson").asText()).contains("399999").contains("name is required");
            JsonNode mirror = http.get(admin, "/api/admin/tenants/acme/mirror/MATERIAL").expect(200).json();
            assertThat(mirror.get("total").asInt()).isEqualTo(14);
        }
    }

    @Nested
    class Security {

        @Test
        void everyApiNeedsAToken() {
            assertThat(http.get(null, "/api/cases").status()).isEqualTo(401);
            assertThat(http.get("garbage", "/api/cases").status()).isEqualTo(401);
            assertThat(http.post(null, "/api/auth/login", Map.of("username", "admin", "password", "nope")).status()).isEqualTo(401);
        }

        @Test
        void adminsAndCustomersStayOnTheirOwnSide() {
            String customer = http.login("demo.user", "demo123");
            assertThat(http.get(customer, "/api/admin/tenants").status()).isEqualTo(403);
            assertThat(http.get(admin, "/api/cases").status()).isEqualTo(403);
            assertThat(http.get(customer, "/api/me").expect(200).json().get("tenantId").asText()).isEqualTo("demo");
            assertThat(http.get(admin, "/api/admin/me").expect(200).json().get("role").asText()).isEqualTo("ADMIN");
        }

        @Test
        void oneCustomerCannotSeeOrTouchAnothersData() {
            String acme = http.login("acme.user", "acme123");
            String demo = http.login("demo.user", "demo123");
            JsonNode acmeCases = http.get(acme, "/api/cases").expect(200).json();
            JsonNode demoCases = http.get(demo, "/api/cases").expect(200).json();
            assertThat(list(acmeCases)).extracting(c -> c.get("hospitalName").asText()).noneMatch(n -> n.contains("Apollo"));
            assertThat(list(demoCases)).extracting(c -> c.get("hospitalName").asText()).noneMatch(n -> n.contains("Charité"));

            String acmeCaseId = acmeCases.get(0).get("id").asText();
            assertThat(http.get(demo, "/api/cases/" + acmeCaseId).status()).isEqualTo(404);
            assertThat(http.post(demo, "/api/cases/" + acmeCaseId + "/cancel", Map.of("reason", "x")).status()).isEqualTo(404);
            assertThat(http.get(acme, "/api/cases/" + acmeCaseId).status()).isEqualTo(200);

            long acmeKits = http.get(acme, "/api/kits").expect(200).json().size();
            long demoKits = http.get(demo, "/api/kits").expect(200).json().size();
            assertThat(acmeKits).isEqualTo(9);
            assertThat(demoKits).isEqualTo(16);
        }

        @Test
        void aDisabledCustomerCannotSignIn() {
            String tenant = newTenant("off");
            http.login(tenant + ".user", "secret1");
            http.put(admin, "/api/admin/tenants/" + tenant, Map.of("active", false)).expect(200);
            assertThat(http.post(null, "/api/auth/login", Map.of("username", tenant + ".user", "password", "secret1")).status())
                    .isEqualTo(401);
        }

        @Test
        void secretsAreWriteOnly() {
            String tenant = newTenant("sec");
            JsonNode c = clientCredentialsSap(tenant);
            String body = http.get(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText()).expect(200).body();
            assertThat(body).doesNotContain(SimState.CLIENT_SECRET);
            assertThat(c.at("/secrets/clientSecret").asBoolean()).isTrue();

            // Saving without the secret keeps it; an empty string clears it.
            http.put(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText(), Map.of("name", "Renamed")).expect(200);
            assertThat(http.post(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText() + "/test", Map.of())
                    .expect(200).json().get("ok").asBoolean()).isTrue();
        }

        @Test
        void tenantsCannotReachEachOthersIntegrations() {
            String a = newTenant("ia");
            String b = newTenant("ib");
            JsonNode c = clientCredentialsSap(a);
            assertThat(http.get(admin, "/api/admin/tenants/" + b + "/connections/" + c.get("id").asText()).status()).isEqualTo(404);
            assertThat(http.get(admin, "/api/admin/tenants/" + b + "/connections").json()).isEmpty();
        }
    }

    @Nested
    class OAuth {

        @Test
        void clientCredentialsTokenIsFetchedOnceAndReused() {
            String tenant = newTenant("cc");
            JsonNode c = clientCredentialsSap(tenant);
            int before = sim.tokenRequests();
            JsonNode test = http.post(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText() + "/test", Map.of())
                    .expect(200).json();
            assertThat(test.get("ok").asBoolean()).as(test.toString()).isTrue();
            assertThat(test.get("steps").get(0).get("name").asText()).contains("OAuth");
            syncAll(tenant);
            assertThat(sim.tokenRequests() - before).as("one token for the test, reused by every sync call").isEqualTo(1);
        }

        @Test
        void anExpiredTokenIsReplacedTransparently() {
            String tenant = newTenant("exp");
            clientCredentialsSap(tenant);
            syncAll(tenant);
            int before = sim.tokenRequests();
            sim.expireAllTokens();
            JsonNode runs = syncAll(tenant);
            assertThat(list(runs)).allSatisfy(r -> assertThat(r.get("status").asText()).isIn("SUCCESS", "PARTIAL"));
            assertThat(sim.tokenRequests() - before).isEqualTo(1);
        }

        @Test
        void wrongClientSecretIsReportedClearly() {
            String tenant = newTenant("bad");
            JsonNode c = sapPreset(tenant, "OAUTH2_CLIENT_CREDENTIALS", Map.of("tokenUrl", sim() + "/oauth/token",
                    "clientId", SimState.CLIENT_ID, "clientSecret", "wrong"));
            JsonNode test = http.post(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText() + "/test", Map.of())
                    .expect(200).json();
            assertThat(test.get("ok").asBoolean()).isFalse();
            assertThat(test.at("/steps/0/detail").asText()).contains("invalid_client");
            JsonNode runs = syncAll(tenant);
            assertThat(runs.get(0).get("status").asText()).isEqualTo("FAILED");
            assertThat(runs.get(0).get("message").asText()).contains("Token request rejected");
        }

        @Test
        void passwordGrantWorksAndKeepsARefreshToken() {
            String tenant = newTenant("pw");
            JsonNode c = sapPreset(tenant, "OAUTH2_PASSWORD", Map.of("tokenUrl", sim() + "/oauth/token",
                    "clientId", SimState.CLIENT_ID, "clientSecret", SimState.CLIENT_SECRET,
                    "username", SimState.SAP_USER, "password", SimState.SAP_PASSWORD));
            syncAll(tenant);
            JsonNode view = http.get(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText()).json();
            assertThat(view.at("/token/hasAccessToken").asBoolean()).isTrue();
            assertThat(view.at("/token/hasRefreshToken").asBoolean()).isTrue();

            // An expired access token is renewed with the refresh token, not the password.
            sim.expireAllTokens();
            assertThat(list(syncAll(tenant))).allSatisfy(r -> assertThat(r.get("status").asText()).isNotEqualTo("FAILED"));
        }

        @Test
        void authorizationCodeFlowThroughConsentAndCallback() {
            String tenant = newTenant("ac");
            JsonNode c = sapPreset(tenant, "OAUTH2_AUTHORIZATION_CODE", Map.of("tokenUrl", sim() + "/oauth/token",
                    "authorizeUrl", sim() + "/oauth/authorize", "clientId", SimState.CLIENT_ID,
                    "clientSecret", SimState.CLIENT_SECRET, "scope", "API_BAPI"));
            String id = c.get("id").asText();

            // Before consent the connection cannot be used, and says why.
            JsonNode before = syncAll(tenant);
            assertThat(before.get(0).get("message").asText()).contains("Click Authorize");

            String authorizeUrl = http.get(admin, "/api/admin/tenants/" + tenant + "/connections/" + id
                    + "/oauth/authorize-url?redirectBase=" + http.base()).expect(200).json().get("url").asText();
            assertThat(authorizeUrl).contains("response_type=code").contains("state=");

            // The admin's browser: consent page -> Allow -> redirect to our callback.
            String consent = http.get(null, authorizeUrl).expect(200).body();
            Matcher allow = Pattern.compile("id=\"approve\" href=\"([^\"]+)\"").matcher(consent);
            assertThat(allow.find()).isTrue();
            Http.Response decision = http.get(null, http.base() + allow.group(1).replace("&amp;", "&"));
            assertThat(decision.status()).isEqualTo(302);
            String callback = decision.raw().headers().firstValue("Location").orElseThrow();
            assertThat(callback).startsWith(http.base() + "/api/oauth/callback?code=");
            Http.Response done = http.get(null, callback);
            assertThat(done.body()).contains("Connected");

            JsonNode view = http.get(admin, "/api/admin/tenants/" + tenant + "/connections/" + id).json();
            assertThat(view.at("/token/hasRefreshToken").asBoolean()).isTrue();
            assertThat(list(syncAll(tenant))).allSatisfy(r -> assertThat(r.get("status").asText()).isNotEqualTo("FAILED"));

            // A replayed callback is refused: the state is single use.
            assertThat(http.get(null, callback).body()).contains("unknown or has expired");
        }

        @Test
        void deniedConsentIsReported() {
            String tenant = newTenant("deny");
            JsonNode c = sapPreset(tenant, "OAUTH2_AUTHORIZATION_CODE", Map.of("tokenUrl", sim() + "/oauth/token",
                    "authorizeUrl", sim() + "/oauth/authorize", "clientId", SimState.CLIENT_ID, "clientSecret", SimState.CLIENT_SECRET));
            String url = http.get(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText()
                    + "/oauth/authorize-url?redirectBase=" + http.base()).json().get("url").asText();
            Matcher deny = Pattern.compile("id=\"deny\" href=\"([^\"]+)\"").matcher(http.get(null, url).body());
            assertThat(deny.find()).isTrue();
            String callback = http.get(null, http.base() + deny.group(1).replace("&amp;", "&")).raw().headers().firstValue("Location").orElseThrow();
            assertThat(http.get(null, callback).body()).contains("access_denied");
        }
    }

    @Nested
    class SapBapiConfiguration {

        @Test
        void offsetPagingFetchesEveryPage() {
            String tenant = newTenant("page");
            clientCredentialsSap(tenant);
            JsonNode materials = endpointsByEntity(tenant).get("MATERIAL");
            ObjectNode update = http.mapper().createObjectNode().put("pageSize", 4);
            update.putNull("fanOutEntity");
            http.put(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + materials.get("id").asText(), update).expect(200);
            JsonNode run = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + materials.get("id").asText() + "/sync", null)
                    .expect(200).json();
            assertThat(run.get("requests").asInt()).as("15 records / 4 per page").isEqualTo(4);
            assertThat(run.get("fetched").asInt()).isEqualTo(15);
            assertThat(run.get("upserted").asInt()).isEqualTo(14);
        }

        @Test
        void fanOutNeedsItsParentsFirst() {
            String tenant = newTenant("fan");
            clientCredentialsSap(tenant);
            JsonNode bom = endpointsByEntity(tenant).get("KIT_BOM_LINE");
            JsonNode run = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + bom.get("id").asText() + "/sync", null)
                    .expect(200).json();
            assertThat(run.get("status").asText()).isEqualTo("FAILED");
            assertThat(run.get("message").asText()).contains("sync kit templates first");

            JsonNode all = syncAll(tenant);
            JsonNode bomRun = list(all).stream().filter(r -> r.get("entity").asText().equals("KIT_BOM_LINE")).findFirst().orElseThrow();
            assertThat(bomRun.get("requests").asInt()).as("one CSAP_MAT_BOM_READ per kit").isEqualTo(3);
            assertThat(bomRun.get("upserted").asInt()).isEqualTo(15);
        }

        @Test
        void bindingIsRefusedUntilTheDataIsThere() {
            String tenant = newTenant("bind");
            clientCredentialsSap(tenant);
            Http.Response refused = http.put(admin, "/api/admin/tenants/" + tenant + "/bindings/MATERIAL_CATALOG", Map.of("connectorId", "api"));
            assertThat(refused.status()).isEqualTo(400);
            assertThat(refused.json().get("message").asText()).contains("Material master has no mirrored records");

            syncAll(tenant);
            JsonNode overview = http.get(admin, "/api/admin/tenants/" + tenant + "/integration/overview").expect(200).json();
            assertThat(list(overview)).allSatisfy(c -> assertThat(c.get("apiReady").asBoolean()).as(c.toString()).isTrue());
            bindAllToApi(tenant);
            assertThat(http.put(admin, "/api/admin/tenants/" + tenant + "/bindings/STOCK", Map.of("connectorId", "nope")).status())
                    .isEqualTo(400);
        }

        @Test
        void aCustomerRunsAFullCaseAgainstSap() {
            String tenant = newTenant("flow");
            // Acme's SAP price list is in euros, so this customer bills in euros.
            http.put(admin, "/api/admin/tenants/" + tenant + "/settings/currency", Map.of("baseCurrency", "EUR", "locale", "de-DE")).expect(200);
            clientCredentialsSap(tenant);
            syncAll(tenant);
            bindAllToApi(tenant);
            String user = http.login(tenant + ".user", "secret1");

            // Loose implants only: no trays needed, so the case can run straight to invoicing.
            JsonNode booked = http.post(http.salesRep(user, tenant + ".rep"), "/api/bookings", Map.of("hospitalId", "100002", "surgeonId", "200002", "repId", "300002",
                    "surgeryDate", LocalDate.now().plusDays(3).toString(), "notes", "",
                    "items", List.of(Map.of("itemType", "MATERIAL", "itemId", "300205", "quantity", 3)))).expect(200).json();
            String caseId = booked.at("/reservations/0/id").asText();
            String caseNumber = booked.at("/reservations/0/reservationNumber").asText();

            JsonNode result = http.post(user, "/api/cases/" + caseId + "/demo/advance-to", Map.of("status", "INVOICED")).expect(200).json();
            assertThat(result.get("status").asText()).isEqualTo("INVOICED");

            JsonNode detail = http.get(user, "/api/cases/" + caseId).expect(200).json();
            assertThat(detail.at("/summary/status").asText()).isEqualTo("INVOICED");
            assertThat(detail.get("goodsIssueDocument").asText()).startsWith("49");
            assertThat(detail.toString()).contains("for EUR ");
            assertThat(list(detail.get("timeline"))).allSatisfy(e ->
                    assertThat(e.get("actor").asText()).as("actor is the signed-in user").isEqualTo(e.get("type").asText().equals("CASE_BOOKED") ? tenant + ".rep" : tenant + ".user"));

            ObjectNode issue = new ArrayList<>(sim.received).reversed().stream()
                    .filter(r -> r.get("operation").asText().equals("BAPI_GOODSMVT_CREATE")
                            && r.at("/request/GOODSMVT_HEADER/REF_DOC_NO").asText().equals(caseNumber))
                    .findFirst().orElseThrow();
            assertThat(issue.at("/request/GOODSMVT_ITEM/0/MATERIAL").asText()).isEqualTo("000000000000300205");
            ObjectNode bill = new ArrayList<>(sim.received).reversed().stream()
                    .filter(r -> r.get("operation").asText().equals("BAPI_BILLINGDOC_CREATEMULTIPLE")
                            && r.at("/request/BILLINGDATAIN/0/REF_DOC").asText().equals(caseNumber))
                    .findFirst().orElseThrow();
            assertThat(bill.at("/request/BILLINGDATAIN/0/SOLD_TO").asText()).isEqualTo("0000100002");
            assertThat(bill.at("/request/BILLINGDATAIN/0/COND_VALUE").asText()).isEqualTo("120.00");

            JsonNode runs = http.get(admin, "/api/admin/tenants/" + tenant + "/runs").json();
            assertThat(list(runs)).filteredOn(r -> r.get("trigger").asText().equals("TRANSACTION"))
                    .extracting(r -> r.get("entity").asText()).contains("GOODS_MOVEMENT", "BILLING");
        }

        @Test
        void sapRejectionStopsTheCaseAndIsAuditedDespiteRollback() {
            String tenant = newTenant("rej");
            clientCredentialsSap(tenant);
            syncAll(tenant);
            bindAllToApi(tenant);
            // Break the template: SAP gets an unpadded material number and refuses it in RETURN.
            JsonNode gm = endpointsByEntity(tenant).get("GOODS_MOVEMENT");
            String broken = gm.get("requestBodyTemplate").asText().replace("{{materialId|pad:18}}", "{{materialId}}");
            ObjectNode update = http.mapper().createObjectNode().put("requestBodyTemplate", broken);
            update.putNull("fanOutEntity");
            http.put(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + gm.get("id").asText(), update).expect(200);

            String user = http.login(tenant + ".user", "secret1");
            String caseId = http.post(http.salesRep(user, tenant + ".rep"), "/api/bookings", Map.of("hospitalId", "100001", "surgeonId", "200001", "repId", "300001",
                    "surgeryDate", LocalDate.now().plusDays(3).toString(), "notes", "",
                    "items", List.of(Map.of("itemType", "MATERIAL", "itemId", "300203", "quantity", 2)))).expect(200).json().at("/reservations/0/id").asText();
            Http.Response failed = http.post(user, "/api/cases/" + caseId + "/demo/advance-to", Map.of("status", "DISPATCHED"));
            assertThat(failed.status()).isEqualTo(409);
            assertThat(failed.json().get("message").asText()).contains("Goods issue rejected").contains("must be 18 characters");
            // Advance-to is one transaction: the rejection rolls the whole walk back, nothing half-posted.
            assertThat(http.get(user, "/api/cases/" + caseId).json().at("/summary/status").asText()).isEqualTo("BOOKED");

            JsonNode runs = http.get(admin, "/api/admin/tenants/" + tenant + "/runs?endpointId=" + gm.get("id").asText()).json();
            assertThat(runs.get(0).get("status").asText()).isEqualTo("FAILED");
            assertThat(runs.get(0).get("requestSnippet").asText()).contains("BAPI_GOODSMVT_CREATE").contains("\"MATERIAL\" : \"300203\"");
        }

        @Test
        void csrfIsRequiredForWrites() {
            String tenant = newTenant("csrf");
            JsonNode c = clientCredentialsSap(tenant);
            http.put(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText(), Map.of("csrfFetch", false)).expect(200);
            JsonNode gm = endpointsByEntity(tenant).get("GOODS_MOVEMENT");
            JsonNode result = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + gm.get("id").asText() + "/outbound-test",
                    Map.of("send", true)).expect(200).json();
            assertThat(result.get("success").asBoolean()).isFalse();
            assertThat(result.get("httpStatus").asInt()).isEqualTo(403);

            http.put(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText(), Map.of("csrfFetch", true)).expect(200);
            syncAll(tenant);
            JsonNode ok = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + gm.get("id").asText() + "/outbound-test",
                    Map.of("send", true)).expect(200).json();
            assertThat(ok.get("success").asBoolean()).as(ok.toString()).isTrue();
            assertThat(ok.get("documentNumber").asText()).startsWith("49");
        }

        @Test
        void dryRunRendersWithoutSending() {
            String tenant = newTenant("dry");
            clientCredentialsSap(tenant);
            JsonNode billing = endpointsByEntity(tenant).get("BILLING");
            int received = sim.received.size();
            JsonNode r = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + billing.get("id").asText() + "/outbound-test",
                    Map.of()).expect(200).json();
            assertThat(r.get("dryRun").asBoolean()).isTrue();
            assertThat(r.get("requestBody").asText()).contains("BILLINGDATAIN").contains("CASE-TEST-0001");
            assertThat(sim.received.size()).isEqualTo(received);
        }

        @Test
        void fullSyncRemovesWhatTheSystemNoLongerReturns() {
            String tenant = newTenant("full");
            clientCredentialsSap(tenant);
            JsonNode partners = endpointsByEntity(tenant).get("PARTNER");
            String path = "/api/admin/tenants/" + tenant + "/endpoints/" + partners.get("id").asText();
            http.post(admin, path + "/sync", null).expect(200);
            assertThat(http.get(admin, "/api/admin/tenants/" + tenant + "/mirror/PARTNER").json().get("total").asInt()).isEqualTo(9);

            // Narrow the endpoint to hospitals only: the surgeons and reps go.
            ObjectNode filter = http.mapper().createObjectNode().put("filterPath", "KTOKD").put("filterValue", "ZHOS");
            filter.putNull("fanOutEntity");
            http.put(admin, path, filter).expect(200);
            JsonNode run = http.post(admin, path + "/sync", null).expect(200).json();
            assertThat(run.get("removed").asInt()).isEqualTo(6);
            assertThat(http.get(admin, "/api/admin/tenants/" + tenant + "/mirror/PARTNER").json().get("total").asInt()).isEqualTo(3);

            // A filter that matches nothing does not wipe the mirror.
            filter.put("filterValue", "NOTHING");
            http.put(admin, path, filter).expect(200);
            JsonNode empty = http.post(admin, path + "/sync", null).expect(200).json();
            assertThat(empty.get("status").asText()).isEqualTo("PARTIAL");
            assertThat(empty.get("message").asText()).contains("kept rather than wiped");
            assertThat(http.get(admin, "/api/admin/tenants/" + tenant + "/mirror/PARTNER").json().get("total").asInt()).isEqualTo(3);
        }

        @Test
        void deletingAConnectionTakesItsEndpointsAndMirror() {
            String tenant = newTenant("del");
            JsonNode c = clientCredentialsSap(tenant);
            syncAll(tenant);
            http.delete(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText()).expect(200);
            assertThat(http.get(admin, "/api/admin/tenants/" + tenant + "/endpoints").json()).isEmpty();
            assertThat(http.get(admin, "/api/admin/tenants/" + tenant + "/mirror/MATERIAL").json().get("total").asInt()).isZero();
        }
    }

    /** Zenith's journey: a non-SAP REST API configured from scratch with discovery and auto-mapping. */
    @Nested
    class RestFromScratch {

        @Test
        void discoverAutoMapPreviewSyncAndRun() {
            String tenant = newTenant("rest");
            http.put(admin, "/api/admin/tenants/" + tenant + "/settings/currency", Map.of("baseCurrency", "USD", "locale", "en-US")).expect(200);
            JsonNode c = http.post(admin, "/api/admin/tenants/" + tenant + "/connections/from-preset", Map.of(
                    "presetId", "generic-rest", "name", "Zenith API", "baseUrl", sim() + "/rest/v1",
                    "authType", "API_KEY", "apiKeyName", "X-API-Key", "apiKeyValue", SimState.REST_API_KEY)).expect(200).json();
            assertThat(http.post(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText() + "/test", Map.of())
                    .json().get("ok").asBoolean()).isTrue();

            Map<String, JsonNode> eps = endpointsByEntity(tenant);
            for (String entity : List.of("MATERIAL", "KIT_TEMPLATE", "PARTNER", "STOCK")) {
                String base = "/api/admin/tenants/" + tenant + "/endpoints/" + eps.get(entity).get("id").asText();
                JsonNode d = http.post(admin, base + "/discover", Map.of()).expect(200).json();
                assertThat(d.get("recordsPath").asText()).isEqualTo("data");
                assertThat(d.get("recordCount").asInt()).isPositive();
                JsonNode suggestions = d.get("suggestions");
                http.put(admin, base + "/mappings", suggestions).expect(200);
                JsonNode preview = http.post(admin, base + "/preview", Map.of()).expect(200).json();
                assertThat(preview.get("invalid").asInt()).withFailMessage("%s: %s", entity, preview).isZero();
                assertThat(preview.get("unmappedRequired")).as(entity).isEmpty();
            }
            // Kits come first so the per-kit component call has parents to fan out over.
            http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + eps.get("KIT_TEMPLATE").get("id").asText() + "/sync", null).expect(200);
            String bom = "/api/admin/tenants/" + tenant + "/endpoints/" + eps.get("KIT_BOM_LINE").get("id").asText();
            JsonNode bomDiscovery = http.post(admin, bom + "/discover", Map.of()).expect(200).json();
            assertThat(bomDiscovery.get("recordsPath").asText()).isEqualTo("data.components");
            assertThat(bomDiscovery.at("/context/id").asText()).isEqualTo("ZK-HIP");
            http.put(admin, bom + "/mappings", bomDiscovery.get("suggestions")).expect(200);
            assertThat(http.post(admin, bom + "/preview", Map.of()).json().get("invalid").asInt()).isZero();

            JsonNode runs = syncAll(tenant);
            assertThat(list(runs)).allSatisfy(r -> assertThat(r.get("status").asText()).as(r.toString()).isEqualTo("SUCCESS"));
            JsonNode products = list(runs).stream().filter(r -> r.get("entity").asText().equals("MATERIAL")).findFirst().orElseThrow();
            assertThat(products.get("requests").asInt()).as("9 products, 4 per page, next links").isEqualTo(3);
            assertThat(products.get("fetched").asInt()).isEqualTo(9);

            // Outbound: map the REST responses' document numbers.
            String movements = "/api/admin/tenants/" + tenant + "/endpoints/" + eps.get("GOODS_MOVEMENT").get("id").asText();
            JsonNode sent = http.post(admin, movements + "/outbound-test", Map.of("send", true)).expect(200).json();
            assertThat(sent.get("httpStatus").asInt()).isEqualTo(201);
            JsonNode suggested = http.post(admin, movements + "/auto-map", null).expect(200).json();
            assertThat(list(suggested)).anySatisfy(m -> {
                assertThat(m.get("targetField").asText()).isEqualTo("documentNumber");
                assertThat(m.get("sourcePath").asText()).isEqualTo("id");
            });
            http.put(admin, movements + "/mappings", suggested).expect(200);
            String invoices = "/api/admin/tenants/" + tenant + "/endpoints/" + eps.get("BILLING").get("id").asText();
            http.post(admin, invoices + "/outbound-test", Map.of("send", true)).expect(200);
            http.put(admin, invoices + "/mappings", List.of(
                    Map.of("targetField", "documentNumber", "sourcePath", "invoice.number", "transform", "NONE"),
                    Map.of("targetField", "totalAmount", "sourcePath", "invoice.total", "transform", "NONE"),
                    Map.of("targetField", "currency", "sourcePath", "invoice.currency", "transform", "NONE"))).expect(200);
            JsonNode invoicePreview = http.post(admin, invoices + "/preview", Map.of()).expect(200).json();
            assertThat(invoicePreview.at("/rows/0/output/documentNumber").asText()).startsWith("INV-");

            bindAllToApi(tenant);
            String user = http.login(tenant + ".user", "secret1");
            JsonNode kits = http.get(user, "/api/master/kit-templates").expect(200).json();
            assertThat(list(kits)).extracting(k -> k.get("name").asText()).containsExactlyInAnyOrder("Primary Hip Set", "Reverse Shoulder Set");
            JsonNode hip = list(kits).stream().filter(k -> k.get("id").asText().equals("ZK-HIP")).findFirst().orElseThrow();
            assertThat(hip.get("bom")).hasSize(6);
            assertThat(list(hip.get("bom"))).anySatisfy(l -> assertThat(l.get("critical").asBoolean()).isFalse());
            JsonNode reps = http.get(user, "/api/master/partners?type=SALES_REP").expect(200).json();
            assertThat(list(reps)).extracting(r -> r.get("name").asText()).containsExactly("Jordan Ellis");

            String caseId = http.post(http.salesRep(user, tenant + ".rep"), "/api/bookings", Map.of("hospitalId", "ACC-H1", "surgeonId", "ACC-S1", "repId", "ACC-R1",
                    "surgeryDate", LocalDate.now().plusDays(4).toString(), "notes", "",
                    "items", List.of(Map.of("itemType", "MATERIAL", "itemId", "ZS-2006", "quantity", 5)))).expect(200).json().at("/reservations/0/id").asText();
            JsonNode invoiced = http.post(user, "/api/cases/" + caseId + "/demo/advance-to", Map.of("status", "INVOICED")).expect(200).json();
            assertThat(invoiced.get("status").asText()).isEqualTo("INVOICED");
            assertThat(http.get(user, "/api/cases/" + caseId).json().toString()).contains("SM-").contains("INV-");
        }

        @Test
        void wrongApiKeyAndUnreachableHostsAreExplained() {
            String tenant = newTenant("key");
            JsonNode c = http.post(admin, "/api/admin/tenants/" + tenant + "/connections", Map.of(
                    "name", "Bad key", "baseUrl", sim() + "/rest/v1", "authType", "API_KEY", "apiKeyValue", "nope")).expect(200).json();
            JsonNode test = http.post(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText() + "/test", Map.of()).json();
            assertThat(test.get("ok").asBoolean()).isFalse();
            assertThat(test.at("/steps/0/detail").asText()).contains("401").contains("credentials rejected");

            JsonNode dead = http.post(admin, "/api/admin/tenants/" + tenant + "/connections", Map.of(
                    "name", "Dead", "baseUrl", "http://127.0.0.1:1", "timeoutMs", 2000)).expect(200).json();
            JsonNode deadTest = http.post(admin, "/api/admin/tenants/" + tenant + "/connections/" + dead.get("id").asText() + "/test", Map.of()).json();
            assertThat(deadTest.at("/steps/0/detail").asText()).contains("Could not reach");
        }

        @Test
        void aPastedSampleIsEnoughToMapBeforeTheApiExists() {
            String tenant = newTenant("paste");
            JsonNode c = http.post(admin, "/api/admin/tenants/" + tenant + "/connections",
                    Map.of("name", "Future ERP", "baseUrl", "https://erp.example.com")).expect(200).json();
            JsonNode e = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints", Map.of("connectionId", c.get("id").asText(),
                    "name", "Stock feed", "entity", "STOCK", "path", "/stock")).expect(200).json();
            String sample = "{\"payload\":{\"rows\":[{\"item\":{\"code\":\"X1\"},\"site\":\"W1\",\"qty\":\"12.000\",\"blocked\":\"1.000\"}]}}";
            JsonNode d = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + e.get("id").asText() + "/discover",
                    Map.of("sampleJson", sample)).expect(200).json();
            assertThat(d.get("source").asText()).isEqualTo("pasted");
            assertThat(d.get("recordsPath").asText()).isEqualTo("payload.rows");
            List<Map<String, String>> mappings = new ArrayList<>(List.of(
                    Map.of("targetField", "materialId", "sourcePath", "item.code"),
                    Map.of("targetField", "plant", "sourcePath", "site"),
                    Map.of("targetField", "quantityOnHand", "sourcePath", "qty", "transform", "TO_INTEGER"),
                    Map.of("targetField", "quantityBlocked", "sourcePath", "blocked")));
            JsonNode preview = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + e.get("id").asText() + "/preview",
                    Map.of("mappings", mappings)).expect(200).json();
            assertThat(preview.get("invalid").asInt()).isZero().as("'1.000' parses as a whole number");
            assertThat(preview.at("/rows/0/output/quantityOnHand").asInt()).isEqualTo(12);
        }
    }

    @Nested
    class Validation {

        @Test
        void badConfigurationIsRejectedWithAReason() {
            String tenant = newTenant("val");
            String base = "/api/admin/tenants/" + tenant;
            assertThat(http.post(admin, base + "/connections", Map.of("name", "x", "baseUrl", "ftp://nope")).json()
                    .get("message").asText()).contains("absolute http(s) URL");
            assertThat(http.post(admin, base + "/connections", Map.of("name", "x", "baseUrl", "https://a.example",
                    "authType", "OAUTH2_CLIENT_CREDENTIALS")).json().get("message").asText()).contains("Token URL is required");
            assertThat(http.post(admin, base + "/connections", Map.of("name", "x", "baseUrl", "https://a.example",
                    "defaultHeadersJson", "[1]")).json().get("message").asText()).contains("JSON object");

            String conn = http.post(admin, base + "/connections", Map.of("name", "ok", "baseUrl", "https://a.example")).expect(200).json()
                    .get("id").asText();
            Http.Response noPageParam = http.post(admin, base + "/endpoints", Map.of("connectionId", conn, "name", "e", "entity", "MATERIAL",
                    "path", "/m", "paginationType", "OFFSET"));
            assertThat(noPageParam.status()).isEqualTo(400);
            String ep = http.post(admin, base + "/endpoints", Map.of("connectionId", conn, "name", "e", "entity", "MATERIAL", "path", "/m"))
                    .expect(200).json().get("id").asText();
            assertThat(http.put(admin, base + "/endpoints/" + ep + "/mappings", List.of(Map.of("targetField", "colour", "sourcePath", "x")))
                    .json().get("message").asText()).contains("'colour' is not a field of Material master");
            assertThat(http.put(admin, base + "/endpoints/" + ep + "/mappings", List.of(Map.of("targetField", "type", "sourcePath", "x",
                    "transform", "VALUE_MAP"))).json().get("message").asText()).contains("needs an argument");
            assertThat(http.post(admin, base + "/endpoints", Map.of("connectionId", conn, "name", "e", "entity", "MATERIAL", "path", "/m",
                    "fanOutEntity", "MATERIAL")).status()).isEqualTo(400);
            assertThat(http.post(admin, "/api/admin/tenants", Map.of("id", "Bad Id!", "name", "x")).status()).isEqualTo(400);
            assertThat(http.get(admin, "/api/admin/tenants/nope/connections").status()).isEqualTo(404);
        }

        @Test
        void theCatalogDescribesEverythingTheAdminNeeds() {
            JsonNode catalog = http.get(admin, "/api/admin/integration/catalog").expect(200).json();
            assertThat(list(catalog.get("entities"))).extracting(e -> e.get("name").asText())
                    .containsExactly("MATERIAL", "KIT_TEMPLATE", "KIT_BOM_LINE", "PARTNER", "STOCK", "GOODS_MOVEMENT", "BILLING");
            JsonNode material = catalog.get("entities").get(0);
            assertThat(list(material.get("fields"))).anySatisfy(f -> {
                assertThat(f.get("name").asText()).isEqualTo("type");
                assertThat(f.get("required").asBoolean()).isTrue();
                assertThat(((ArrayNode) f.get("allowedValues"))).hasSize(2);
            });
            assertThat(list(catalog.get("presets"))).extracting(p -> p.get("id").asText()).contains("sap-bapi", "sap-odata", "generic-rest");
            assertThat(list(catalog.get("authTypes"))).hasSize(7);
        }
    }

    @Nested
    class SapOData {

        @Test
        void odataPresetSyncsWithBasicAuthAndNextLinks() {
            String tenant = newTenant("odata");
            http.post(admin, "/api/admin/tenants/" + tenant + "/connections/from-preset", Map.of("presetId", "sap-odata",
                    "baseUrl", sim() + "/sap", "authType", "BASIC", "username", SimState.SAP_USER, "password", SimState.SAP_PASSWORD)).expect(200);
            JsonNode runs = syncAll(tenant);
            Map<String, JsonNode> byEntity = new HashMap<>();
            runs.forEach(r -> byEntity.put(r.get("entity").asText(), r));
            assertThat(byEntity.get("MATERIAL").get("upserted").asInt()).isEqualTo(14);
            assertThat(byEntity.get("PARTNER").get("requests").asInt()).as("9 partners, 4 per page via d.__next").isEqualTo(3);
            assertThat(byEntity.get("PARTNER").get("upserted").asInt()).isEqualTo(9);
            assertThat(byEntity.get("STOCK").get("status").asText()).isEqualTo("SUCCESS");
            JsonNode mat = http.get(admin, "/api/admin/tenants/" + tenant + "/mirror/MATERIAL?q=Pedicle").json();
            assertThat(mat.at("/records/0/name").asText()).isEqualTo("Pedicle Screw Driver T25");
        }
    }
}
