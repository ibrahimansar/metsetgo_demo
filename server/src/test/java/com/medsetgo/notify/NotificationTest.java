package com.medsetgo.notify;

import com.fasterxml.jackson.databind.JsonNode;
import com.medsetgo.integration.hub.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** Who hears about what, over real HTTP, against the seeded Acme team. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"medsetgo.integration.scheduler.enabled=false", "medsetgo.notifications.email-tick-ms=3600000"})
class NotificationTest {

    @LocalServerPort int port;
    @Autowired SurgeryReminders reminders;
    @Autowired EmailDispatcher emails;

    Http http;
    String boss, rep, cs, other;

    @BeforeEach
    void setUp() {
        http = new Http(port);
        boss = http.login("acme.user", "acme123");
        rep = http.login("acme.rep", "acme123");
        cs = http.login("acme.cs", "acme123");
        other = http.login("demo.user", "demo123");
    }

    /** Notifications about a reservation (by case id) or a booking (by its link). */
    List<JsonNode> inboxFor(String token, String id) {
        JsonNode inbox = http.get(token, "/api/notifications?limit=200").expect(200).json();
        return StreamSupport.stream(inbox.get("items").spliterator(), false)
                .filter(n -> id == null || id.equals(n.path("caseId").asText()) || n.path("link").asText().endsWith("/" + id))
                .toList();
    }

    record Booked(String bookingId, List<String> reservations) {
        String first() {
            return reservations.get(0);
        }
    }

    Booked book(String token, int daysOut, String... materials) {
        List<String> ids = materials.length == 0 ? List.of("300203") : List.of(materials);
        JsonNode b = http.post(token, "/api/bookings", Map.of("hospitalId", "100001", "surgeonId", "200001", "repId", "300001",
                "surgeryDate", LocalDate.now().plusDays(daysOut).toString(), "patientName", "T. Test",
                "items", ids.stream().map(m -> Map.of("itemType", "MATERIAL", "itemId", m, "quantity", 2)).toList())).expect(200).json();
        return new Booked(b.get("id").asText(), StreamSupport.stream(b.get("reservations").spliterator(), false).map(r -> r.get("id").asText()).toList());
    }

    String book(String token, int daysOut) {
        return book(token, daysOut, new String[0]).first();
    }

    @Test
    void eachReservationReachesCustomerServiceAndNotTheBooker() {
        Booked b = book(rep, 30, "300203", "300205");
        for (String reservation : b.reservations()) {
            assertThat(inboxFor(cs, reservation)).singleElement().satisfies(n -> {
                assertThat(n.get("title").asText()).startsWith("New reservation to allocate");
                assertThat(n.get("category").asText()).isEqualTo("BOOKINGS");
                assertThat(n.get("link").asText()).isEqualTo("/reservations/" + reservation);
                assertThat(n.get("actor").asText()).isEqualTo("acme.rep");
            });
        }
        assertThat(inboxFor(boss, b.first())).as("the admin may allocate too").hasSize(1);
        assertThat(inboxFor(rep, b.bookingId())).as("not told about their own click").isEmpty();
        assertThat(inboxFor(other, b.first())).as("another customer").isEmpty();
    }

    @Test
    void theAssignedRepHearsAboutTheBookingOnceNotPerItem() {
        Booked b = book(http.salesRep(boss, "acme.rep2"), 30, "300203", "300205");
        assertThat(inboxFor(rep, b.bookingId())).singleElement().satisfies(n -> {
            assertThat(n.get("title").asText()).endsWith("placed for you");
            assertThat(n.get("link").asText()).isEqualTo("/bookings/" + b.bookingId());
        });
    }

    @Test
    void theRepHearsWhenTheWholeBookingIsReservedAndCustomerServiceWhenEachItemIs() {
        Booked b = book(rep, 30, "300203", "300205");
        http.post(cs, "/api/cases/" + b.first() + "/reserve", null).expect(200);
        assertThat(inboxFor(rep, b.bookingId())).as("one of two items allocated is not news for the rep").isEmpty();
        assertThat(inboxFor(boss, b.first())).anySatisfy(n -> assertThat(n.get("title").asText()).startsWith("Ready to prepare shipment"));
        assertThat(inboxFor(cs, b.first())).as("customer service allocated it themselves")
                .noneMatch(n -> n.get("title").asText().startsWith("Ready to prepare shipment"));

        http.post(cs, "/api/cases/" + b.reservations().get(1) + "/reserve", null).expect(200);
        assertThat(inboxFor(rep, b.bookingId())).singleElement().satisfies(n -> {
            assertThat(n.get("title").asText()).contains("reserved: all material allocated");
            assertThat(n.get("severity").asText()).isEqualTo("SUCCESS");
            assertThat(n.get("link").asText()).isEqualTo("/bookings/" + b.bookingId());
        });
        assertThat(http.get(rep, "/api/bookings/" + b.bookingId()).json().get("status").asText()).isEqualTo("RESERVED");

        JsonNode summary = StreamSupport.stream(http.get(boss, "/api/cases").json().spliterator(), false)
                .filter(c -> c.get("id").asText().equals(b.first())).findFirst().orElseThrow();
        assertThat(summary.get("bookedBy").asText()).isEqualTo("acme.rep");
        assertThat(summary.get("bookingId").asText()).isEqualTo(b.bookingId());
        assertThat(summary.get("stage").asText()).isEqualTo("RESERVED");
    }

    @Test
    void preferencesSilenceACategoryButNeverACriticalAlert() {
        http.put(cs, "/api/notifications/preferences", List.of(Map.of("category", "FINANCE", "inApp", false, "email", false))).expect(200);
        String caseId = book(http.salesRep(boss, "acme.rep2"), 30);
        http.post(boss, "/api/cases/" + caseId + "/demo/advance-to", Map.of("status", "INSPECTED")).expect(200);
        assertThat(inboxFor(cs, caseId)).as("FINANCE switched off").noneMatch(n -> n.get("category").asText().equals("FINANCE"));

        JsonNode prefs = http.get(cs, "/api/notifications/preferences").json();
        assertThat(StreamSupport.stream(prefs.spliterator(), false).filter(p -> p.get("category").asText().equals("FINANCE")))
                .singleElement().satisfies(p -> assertThat(p.get("inApp").asBoolean()).isFalse());
        http.put(cs, "/api/notifications/preferences", List.of(Map.of("category", "FINANCE", "inApp", true, "email", false))).expect(200);

        // Reminders the day before surgery are CRITICAL: delivered even with REMINDERS off.
        http.put(cs, "/api/notifications/preferences", List.of(Map.of("category", "REMINDERS", "inApp", false, "email", false))).expect(200);
        String soon = book(rep, 1);
        reminders.runAll();
        assertThat(inboxFor(cs, soon)).anySatisfy(n -> {
            assertThat(n.get("severity").asText()).isEqualTo("CRITICAL");
            assertThat(n.get("title").asText()).contains("nothing reserved");
        });
        http.put(cs, "/api/notifications/preferences", List.of(Map.of("category", "REMINDERS", "inApp", true, "email", true))).expect(200);
    }

    @Test
    void remindersAreSentOncePerDay() {
        Booked b = book(rep, 2, "300203");
        reminders.runAll();
        reminders.runAll();
        assertThat(inboxFor(cs, b.first())).filteredOn(n -> n.get("category").asText().equals("REMINDERS")).hasSize(1);
        assertThat(inboxFor(rep, b.first())).as("the rep is told too, pointed at the booking").anySatisfy(n -> {
            assertThat(n.get("category").asText()).isEqualTo("REMINDERS");
            assertThat(n.get("link").asText()).isEqualTo("/bookings/" + b.bookingId());
        });
    }

    @Test
    void mentionsReachThePersonAndTheCaseTeamHearsTheRest() {
        String caseId = book(rep, 30);
        JsonNode comment = http.post(boss, "/api/cases/" + caseId + "/comments",
                Map.of("body", "@acme.cs please check the price. @demo.user @nobody.here")).expect(200).json();
        assertThat(comment.get("mentions")).hasSize(3);
        assertThat(inboxFor(cs, caseId).stream().filter(n -> n.get("category").asText().equals("MENTIONS"))).singleElement().satisfies(n -> {
            assertThat(n.get("title").asText()).isEqualTo("Katrin Vogel mentioned you on " + n.get("caseNumber").asText());
        });
        assertThat(inboxFor(rep, caseId)).anySatisfy(n -> assertThat(n.get("category").asText()).isEqualTo("COMMENTS"));
        String demo = http.login("demo.user", "demo123");
        assertThat(inboxFor(demo, caseId)).as("no reaching across customers").isEmpty();

        assertThat(http.get(rep, "/api/cases/" + caseId + "/comments").json()).hasSize(1);
        assertThat(http.post(boss, "/api/cases/" + caseId + "/comments", Map.of("body", "  ")).status()).isEqualTo(400);
        assertThat(http.get(demo, "/api/cases/" + caseId + "/comments").status()).isEqualTo(404);
    }

    @Test
    void mentionsAlsoGoOutByEmail() {
        String caseId = book(rep, 30);
        http.post(boss, "/api/cases/" + caseId + "/comments", Map.of("body", "@acme.cs can we swap the screws?")).expect(200);
        emails.drain();
        JsonNode outbox = http.get(http.login("admin", "admin123"), "/api/admin/outbox").expect(200).json();
        assertThat(StreamSupport.stream(outbox.spliterator(), false))
                .anySatisfy(m -> {
                    assertThat(m.get("toAddress").asText()).isEqualTo("acme.cs@acme.example");
                    assertThat(m.get("subject").asText()).contains("mentioned you");
                    assertThat(m.get("status").asText()).isEqualTo("SENT");
                });
    }

    @Test
    void readingAndMarkingAll() {
        book(rep, 40);
        JsonNode inbox = http.get(cs, "/api/notifications?unreadOnly=true").json();
        assertThat(inbox.get("unread").asLong()).isPositive();
        String id = inbox.get("items").get(0).get("id").asText();
        http.post(cs, "/api/notifications/" + id + "/read", null).expect(200);
        assertThat(http.post(rep, "/api/notifications/" + id + "/read", null).status()).as("someone else's").isEqualTo(404);
        http.post(cs, "/api/notifications/read-all", null).expect(200);
        assertThat(http.get(cs, "/api/notifications").json().get("unread").asLong()).isZero();
    }

    @Test
    void aFailingIntegrationAlertsPlatformAdmins() {
        String admin = http.login("admin", "admin123");
        String tenant = "ntf-" + UUID.randomUUID().toString().substring(0, 6);
        http.post(admin, "/api/admin/tenants", Map.of("id", tenant, "name", "N " + tenant)).expect(200);
        http.post(admin, "/api/admin/tenants/" + tenant + "/connections/from-preset", Map.of("presetId", "sap-bapi",
                "baseUrl", http.base() + "/sim/sap", "authType", "OAUTH2_CLIENT_CREDENTIALS", "tokenUrl", http.base() + "/sim/oauth/token",
                "clientId", "medsetgo-acme", "clientSecret", "wrong")).expect(200);
        http.post(admin, "/api/admin/tenants/" + tenant + "/sync-all", null).expect(200);
        JsonNode inbox = http.get(admin, "/api/admin/notifications").expect(200).json();
        List<JsonNode> mine = StreamSupport.stream(inbox.get("items").spliterator(), false)
                .filter(n -> n.get("title").asText().contains(tenant)).toList();
        assertThat(mine).as("one per failing endpoint, not one per retry").hasSizeBetween(1, 5);
        assertThat(mine.get(0).get("link").asText()).isEqualTo("/admin/customers/" + tenant + "/runs");
    }

    @Test
    void profileAndPasswordChange() {
        String tenant = "pro-" + UUID.randomUUID().toString().substring(0, 6);
        String admin = http.login("admin", "admin123");
        http.post(admin, "/api/admin/tenants", Map.of("id", tenant, "name", "P", "username", tenant + ".u", "password", "secret1")).expect(200);
        String me = http.login(tenant + ".u", "secret1");
        assertThat(http.put(me, "/api/profile", Map.of("currentPassword", "nope", "newPassword", "secret2")).status()).isEqualTo(400);
        assertThat(http.put(me, "/api/profile", Map.of("email", "not-an-email")).status()).isEqualTo(400);
        JsonNode p = http.put(me, "/api/profile", Map.of("displayName", "Pat", "email", "pat@x.example",
                "currentPassword", "secret1", "newPassword", "secret2")).expect(200).json();
        assertThat(p.get("displayName").asText()).isEqualTo("Pat");
        http.login(tenant + ".u", "secret2");
        assertThat(http.get(me, "/api/team/directory").json()).hasSize(1);
    }
}
