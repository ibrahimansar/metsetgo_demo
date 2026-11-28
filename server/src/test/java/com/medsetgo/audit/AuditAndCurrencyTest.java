package com.medsetgo.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.medsetgo.integration.hub.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "medsetgo.integration.scheduler.enabled=false")
class AuditAndCurrencyTest {

    @LocalServerPort int port;
    Http http;
    String admin;

    @BeforeEach
    void setUp() {
        http = new Http(port);
        admin = http.login("admin", "admin123");
    }

    String newTenant(String prefix) {
        String id = prefix + "-" + UUID.randomUUID().toString().substring(0, 6);
        http.post(admin, "/api/admin/tenants", Map.of("id", id, "name", "T " + id, "username", id + ".admin", "password", "secret1")).expect(200);
        return id;
    }

    List<JsonNode> list(JsonNode n) {
        return StreamSupport.stream(n.spliterator(), false).toList();
    }

    List<JsonNode> audit(String tenant) {
        return list(http.get(admin, "/api/admin/audit?limit=500&tenantId=" + tenant).expect(200).json());
    }

    JsonNode change(JsonNode entry, String field) {
        return list(entry.get("changes")).stream().filter(c -> c.get("field").asText().equals(field)).findFirst().orElseThrow();
    }

    @Nested
    class Audit {

        @Test
        void roleAndUserChangesAreRecordedWithWhoAndWhat() {
            String tenant = newTenant("aud");
            String boss = http.login(tenant + ".admin", "secret1");
            JsonNode role = http.post(boss, "/api/team/roles", Map.of("name", "Couriers", "permissions", List.of("CASE_VIEW"))).expect(200).json();
            http.put(boss, "/api/team/roles/" + role.get("id").asText(), Map.of("permissions", List.of("CASE_VIEW", "DISPATCH"))).expect(200);
            http.post(boss, "/api/team/users", Map.of("username", tenant + ".c", "password", "secret1", "roleIds", List.of(role.get("id").asText()))).expect(200);
            http.put(boss, "/api/team/users/" + tenant + ".c", Map.of("active", false, "password", "newpass1")).expect(200);

            List<JsonNode> log = audit(tenant);
            assertThat(log).extracting(e -> e.get("action").asText())
                    .contains("CUSTOMER_CREATED", "USER_CREATED", "ROLE_CREATED", "ROLE_UPDATED", "USER_DISABLED", "PASSWORD_RESET");
            JsonNode updated = log.stream().filter(e -> e.get("action").asText().equals("ROLE_UPDATED")).findFirst().orElseThrow();
            assertThat(updated.get("actor").asText()).isEqualTo(tenant + ".admin");
            assertThat(updated.get("actorType").asText()).isEqualTo("CUSTOMER");
            assertThat(change(updated, "permissions").get("to").asText()).isEqualTo("+ DISPATCH");
            JsonNode created = log.stream().filter(e -> e.get("action").asText().equals("CUSTOMER_CREATED")).findFirst().orElseThrow();
            assertThat(created.get("actor").asText()).isEqualTo("admin");
            assertThat(log).as("newest first").isSortedAccordingTo((a, b) -> b.get("occurredAt").asText().compareTo(a.get("occurredAt").asText()));
        }

        @Test
        void aRefusedChangeLeavesNoTrace() {
            String tenant = newTenant("rb");
            String boss = http.login(tenant + ".admin", "secret1");
            int before = audit(tenant).size();
            http.put(boss, "/api/team/users/" + tenant + ".admin", Map.of("active", false)).expect(400);
            assertThat(audit(tenant)).hasSize(before);
        }

        @Test
        void secretsAreNeverWrittenToTheLog() {
            String tenant = newTenant("sec");
            JsonNode c = http.post(admin, "/api/admin/tenants/" + tenant + "/connections", Map.of("name", "ERP", "baseUrl", "https://erp.example",
                    "authType", "API_KEY", "apiKeyValue", "top-secret-key-1")).expect(200).json();
            http.put(admin, "/api/admin/tenants/" + tenant + "/connections/" + c.get("id").asText(),
                    Map.of("apiKeyValue", "top-secret-key-2", "timeoutMs", 5000)).expect(200);
            String raw = http.get(admin, "/api/admin/audit?tenantId=" + tenant).body();
            assertThat(raw).doesNotContain("top-secret-key");
            JsonNode upd = audit(tenant).stream().filter(e -> e.get("action").asText().equals("CONNECTION_UPDATED")).findFirst().orElseThrow();
            assertThat(change(upd, "apiKey").get("to").asText()).isEqualTo("(changed)");
            assertThat(change(upd, "timeoutMs").get("from").asText()).isEqualTo("15000");
        }

        @Test
        void mappingAndCapabilityChangesAreTraceable() {
            String tenant = newTenant("map");
            JsonNode c = http.post(admin, "/api/admin/tenants/" + tenant + "/connections", Map.of("name", "ERP", "baseUrl", "https://erp.example")).expect(200).json();
            String ep = http.post(admin, "/api/admin/tenants/" + tenant + "/endpoints", Map.of("connectionId", c.get("id").asText(),
                    "name", "Stock", "entity", "STOCK", "path", "/stock")).expect(200).json().get("id").asText();
            http.put(admin, "/api/admin/tenants/" + tenant + "/endpoints/" + ep + "/mappings", List.of(
                    Map.of("targetField", "materialId", "sourcePath", "MATNR", "transform", "STRIP_LEADING_ZEROS"))).expect(200);
            JsonNode mapping = audit(tenant).stream().filter(e -> e.get("action").asText().equals("MAPPING_CHANGED")).findFirst().orElseThrow();
            assertThat(change(mapping, "materialId").get("to").asText()).isEqualTo("MATNR → strip_leading_zeros");
            http.put(admin, "/api/admin/tenants/" + tenant + "/bindings/STOCK", Map.of("connectorId", "mock")).expect(200);
            assertThat(audit(tenant)).noneMatch(e -> e.get("action").asText().equals("CAPABILITY_SWITCHED"))
                    .as("mock to mock is not a change");
        }

        @Test
        void signInsAndFailedSignInsAreRecorded() {
            String tenant = newTenant("si");
            http.login(tenant + ".admin", "secret1");
            assertThat(http.post(null, "/api/auth/login", Map.of("username", tenant + ".admin", "password", "wrong")).status()).isEqualTo(401);
            List<JsonNode> security = list(http.get(admin, "/api/admin/audit?tenantId=" + tenant + "&category=Security").json());
            assertThat(security).extracting(e -> e.get("action").asText()).contains("SIGN_IN", "SIGN_IN_FAILED");
            JsonNode failed = security.stream().filter(e -> e.get("action").asText().equals("SIGN_IN_FAILED")).findFirst().orElseThrow();
            assertThat(failed.get("summary").asText()).isEqualTo("Wrong password");
            assertThat(failed.get("actor").asText()).isEqualTo(tenant + ".admin");
            assertThat(failed.get("ipAddress").asText()).isNotBlank();
        }

        @Test
        void customersSeeTheirOwnLogOnlyAndOnlyWithTheRightRole() {
            String tenant = newTenant("own");
            // MedsetGo staff configure this customer's integration...
            http.post(admin, "/api/admin/tenants/" + tenant + "/connections", Map.of("name", "ERP", "baseUrl", "https://erp.example")).expect(200);
            String boss = http.login(tenant + ".admin", "secret1");
            List<JsonNode> mine = list(http.get(boss, "/api/team/audit?limit=500").expect(200).json());
            assertThat(mine).isNotEmpty().allSatisfy(e -> assertThat(e.get("tenantId").asText()).isEqualTo(tenant));
            // ...and the customer can see that they did.
            assertThat(mine).anySatisfy(e -> {
                assertThat(e.get("action").asText()).isEqualTo("CONNECTION_CREATED");
                assertThat(e.get("actor").asText()).isEqualTo("admin");
            });
            String viewerRole = list(http.get(boss, "/api/team/roles").json()).stream()
                    .filter(r -> r.get("key").asText().equals("sales-rep")).findFirst().orElseThrow().get("id").asText();
            http.post(boss, "/api/team/users", Map.of("username", tenant + ".v", "password", "secret1", "roleIds", List.of(viewerRole))).expect(200);
            assertThat(http.get(http.login(tenant + ".v", "secret1"), "/api/team/audit").status()).isEqualTo(403);
            assertThat(http.get(boss, "/api/admin/audit").status()).isEqualTo(403);
        }

        @Test
        void filtersAndCsvExport() {
            String tenant = newTenant("csv");
            String boss = http.login(tenant + ".admin", "secret1");
            http.post(boss, "/api/team/roles", Map.of("name", "=HYPERLINK(\"x\")", "permissions", List.of("CASE_VIEW"))).expect(200);
            assertThat(list(http.get(admin, "/api/admin/audit?tenantId=" + tenant + "&action=ROLE_CREATED").json())).hasSize(1);
            assertThat(list(http.get(admin, "/api/admin/audit?tenantId=" + tenant + "&q=hyperlink").json())).hasSize(1);
            assertThat(list(http.get(admin, "/api/admin/audit?tenantId=" + tenant + "&from=" + LocalDate.now().plusDays(1)).json())).isEmpty();
            Http.Response csv = http.get(admin, "/api/admin/audit/export?tenantId=" + tenant);
            assertThat(csv.status()).isEqualTo(200);
            assertThat(csv.raw().headers().firstValue("Content-Disposition").orElse("")).contains("attachment").contains(tenant);
            assertThat(csv.body()).startsWith("time,customer,actor").contains("Role created").contains("\"'=HYPERLINK");
        }
    }

    @Nested
    class Currency {

        @Test
        void defaultsCatalogAndValidation() {
            String tenant = newTenant("cur");
            String boss = http.login(tenant + ".admin", "secret1");
            JsonNode s = http.get(boss, "/api/settings/currency").expect(200).json();
            assertThat(s.get("baseCurrency").asText()).isEqualTo("INR");
            JsonNode catalog = http.get(boss, "/api/settings/currency/catalog").expect(200).json();
            assertThat(list(catalog.get("common"))).extracting(c -> c.get("code").asText()).contains("EUR", "USD", "INR", "JPY");
            assertThat(list(catalog.get("common"))).filteredOn(c -> c.get("code").asText().equals("JPY"))
                    .allSatisfy(c -> assertThat(c.get("decimals").asInt()).isZero());
            assertThat(http.put(boss, "/api/settings/currency", Map.of("baseCurrency", "XYZ")).status()).isEqualTo(400);
            assertThat(http.put(boss, "/api/settings/currency", Map.of("baseCurrency", "DEM")).json().get("message").asText()).contains("withdrawn");
            assertThat(list(catalog.get("all"))).extracting(c -> c.get("code").asText()).doesNotContain("DEM", "FRF", "USN", "CLF").contains("CHF", "KES");
            assertThat(http.put(boss, "/api/settings/currency", Map.of("locale", "klingon")).status()).isEqualTo(400);
            assertThat(http.put(boss, "/api/settings/currency/rates/INR", Map.of("rate", 2)).json().get("message").asText()).contains("base currency");
            assertThat(http.put(boss, "/api/settings/currency/rates/EUR", Map.of("rate", -1)).status()).isEqualTo(400);
            JsonNode config = http.get(boss, "/api/config").expect(200).json();
            assertThat(config.at("/money/currency").asText()).isEqualTo("INR");
            assertThat(config.at("/money/locale").asText()).isEqualTo("en-IN");
        }

        @Test
        void onlyManageSettingsMayChangeIt() {
            String rep = http.login("acme.rep", "acme123");
            assertThat(http.get(rep, "/api/settings/currency").status()).as("everyone may read").isEqualTo(200);
            assertThat(http.put(rep, "/api/settings/currency", Map.of("baseCurrency", "USD")).status()).isEqualTo(403);
            assertThat(http.put(rep, "/api/settings/currency/rates/USD", Map.of("rate", 1)).status()).isEqualTo(403);
        }

        @Test
        void changingTheBaseClearsRatesQuotedAgainstTheOldOne() {
            String tenant = newTenant("base");
            String boss = http.login(tenant + ".admin", "secret1");
            http.put(boss, "/api/settings/currency/rates/EUR", Map.of("rate", "89.5")).expect(200);
            JsonNode after = http.put(boss, "/api/settings/currency", Map.of("baseCurrency", "USD", "locale", "en-US")).expect(200).json();
            assertThat(after.get("rates")).isEmpty();
            JsonNode entry = audit(tenant).stream().filter(e -> e.get("action").asText().equals("CURRENCY_SETTINGS_CHANGED")).findFirst().orElseThrow();
            assertThat(change(entry, "baseCurrency").get("to").asText()).isEqualTo("USD");
            assertThat(change(entry, "exchangeRates").get("to").asText()).contains("cleared 1 rate");
        }

        @Test
        void billingConvertsCataloguePricesIntoTheBaseCurrency() {
            // A customer on the rupee demo price list that bills in dollars.
            String tenant = newTenant("bill");
            String boss = http.login(tenant + ".admin", "secret1");
            http.put(boss, "/api/settings/currency", Map.of("baseCurrency", "USD", "locale", "en-US")).expect(200);
            String caseId = http.post(http.salesRep(boss, tenant + ".rep"), "/api/bookings", Map.of("hospitalId", "HOSP-01", "surgeonId", "SURG-01", "repId", "REP-01",
                    "surgeryDate", LocalDate.now().plusDays(5).toString(), "notes", "",
                    "items", List.of(Map.of("itemType", "MATERIAL", "itemId", "IMP-5005", "quantity", 4)))).expect(200).json().at("/reservations/0/id").asText();

            Http.Response noRate = http.post(boss, "/api/cases/" + caseId + "/demo/advance-to", Map.of("status", "INSPECTED"));
            assertThat(noRate.status()).isEqualTo(409);
            assertThat(noRate.json().get("message").asText()).contains("No exchange rate from INR to USD");

            http.put(boss, "/api/settings/currency/rates/INR", Map.of("rate", "0.012")).expect(200);
            http.post(boss, "/api/cases/" + caseId + "/demo/advance-to", Map.of("status", "INVOICED")).expect(200);
            JsonNode detail = http.get(boss, "/api/cases/" + caseId).expect(200).json();
            JsonNode line = detail.get("billableUsage").get(0);
            assertThat(line.get("currency").asText()).isEqualTo("USD");
            assertThat(line.get("sourceCurrency").asText()).isEqualTo("INR");
            assertThat(line.get("sourceUnitPrice").decimalValue()).isEqualByComparingTo("3100");
            assertThat(line.get("unitPrice").decimalValue()).as("3100 × 0.012, to the cent").isEqualByComparingTo("37.20");
            assertThat(detail.get("billableCurrency").asText()).isEqualTo("USD");
            assertThat(detail.toString()).contains("for USD ");
        }

        @Test
        void seededCustomersBillInTheirOwnCurrencies() {
            assertThat(http.get(http.login("acme.user", "acme123"), "/api/config").json().at("/money/currency").asText()).isEqualTo("EUR");
            assertThat(http.get(http.login("demo.user", "demo123"), "/api/config").json().at("/money/currency").asText()).isEqualTo("INR");
            JsonNode zenith = http.get(admin, "/api/admin/tenants/zenith/settings/currency").expect(200).json();
            assertThat(zenith.get("baseCurrency").asText()).isEqualTo("USD");
            assertThat(list(zenith.get("rates"))).extracting(r -> r.get("currency").asText()).contains("INR", "EUR");
        }
    }
}
