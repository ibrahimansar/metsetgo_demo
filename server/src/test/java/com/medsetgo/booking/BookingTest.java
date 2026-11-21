package com.medsetgo.booking;

import com.fasterxml.jackson.databind.JsonNode;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.integration.hub.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** Bookings and their reservations: the rep's order and customer service's parcels. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "medsetgo.integration.scheduler.enabled=false")
class BookingTest {

    @Nested
    class Statuses {

        @Test
        void eachReservationStageGathersItsLifecycleSteps() {
            assertThat(ReservationStage.of(CaseStatus.BOOKED)).isEqualTo(ReservationStage.BOOKED);
            assertThat(ReservationStage.of(CaseStatus.IN_SET_BUILD)).isEqualTo(ReservationStage.PREPARING_SHIPMENT);
            assertThat(ReservationStage.of(CaseStatus.READY_FOR_DISPATCH)).isEqualTo(ReservationStage.PREPARING_SHIPMENT);
            assertThat(ReservationStage.of(CaseStatus.AT_HOSPITAL)).isEqualTo(ReservationStage.SHIPPED);
            assertThat(ReservationStage.of(CaseStatus.PENDING_RESOLUTION)).isEqualTo(ReservationStage.INSPECTION_IN_PROGRESS);
            assertThat(ReservationStage.of(CaseStatus.INVOICED)).isEqualTo(ReservationStage.COMPLETED);
        }

        @Test
        void aBookingIsAsFarAlongAsItsSlowestItem() {
            assertThat(BookingStatus.of(List.of(CaseStatus.RESERVED, CaseStatus.BOOKED))).isEqualTo(BookingStatus.BOOKING_REQUESTED);
            assertThat(BookingStatus.of(List.of(CaseStatus.RESERVED, CaseStatus.DISPATCHED))).isEqualTo(BookingStatus.RESERVED);
            assertThat(BookingStatus.of(List.of(CaseStatus.AT_HOSPITAL, CaseStatus.DISPATCHED))).as("shipped is not delivered")
                    .isEqualTo(BookingStatus.RESERVED);
            assertThat(BookingStatus.of(List.of(CaseStatus.AT_HOSPITAL, CaseStatus.CLOSED))).isEqualTo(BookingStatus.PROVISIONED);
            assertThat(BookingStatus.of(List.of(CaseStatus.CANCELLED, CaseStatus.RESERVED))).as("a cancelled item does not hold it back")
                    .isEqualTo(BookingStatus.RESERVED);
            assertThat(BookingStatus.of(List.of(CaseStatus.CANCELLED))).isEqualTo(BookingStatus.CANCELLED);
        }
    }

    @LocalServerPort int port;
    Http http;
    String admin, boss, rep, tenant;

    @BeforeEach
    void setUp() {
        http = new Http(port);
        admin = http.login("admin", "admin123");
        tenant = "bkg-" + UUID.randomUUID().toString().substring(0, 6);
        http.post(admin, "/api/admin/tenants", Map.of("id", tenant, "name", "B " + tenant, "username", tenant + ".admin", "password", "secret1")).expect(200);
        boss = http.login(tenant + ".admin", "secret1");
        String repRole = StreamSupport.stream(http.get(boss, "/api/team/roles").json().spliterator(), false)
                .filter(r -> r.get("key").asText().equals("sales-rep")).findFirst().orElseThrow().get("id").asText();
        http.post(boss, "/api/team/users", Map.of("username", tenant + ".rep", "password", "secret1", "roleIds", List.of(repRole),
                "partnerId", "REP-01")).expect(200);
        rep = http.login(tenant + ".rep", "secret1");
    }

    JsonNode book(String token, LocalDate surgery, LocalDate delivery, List<Map<String, Object>> items) {
        Map<String, Object> body = new HashMap<>(Map.of("hospitalId", "HOSP-01", "surgeonId", "SURG-01", "repId", "REP-01",
                "surgeryDate", surgery.toString(), "patientName", "A. Patient", "patientId", "MRN-4411",
                "reference", "Left side, 45mm screws", "items", items));
        if (delivery != null) body.put("deliveryDate", delivery.toString());
        return http.post(token, "/api/bookings", body).expect(200).json();
    }

    static Map<String, Object> item(String type, String id, int qty) {
        return Map.of("itemType", type, "itemId", id, "quantity", qty);
    }

    List<JsonNode> list(JsonNode n) {
        return StreamSupport.stream(n.spliterator(), false).toList();
    }

    @Test
    void oneReservationPerItemCreatedAtOnce() {
        LocalDate surgery = LocalDate.now().plusDays(30);
        JsonNode b = book(rep, surgery, null, List.of(item("KIT", "SP_2", 1), item("MATERIAL", "IMP-5005", 6),
                item("MATERIAL", "INS-1001", 1), item("MATERIAL", "IMP-5005", 4)));
        assertThat(b.get("bookingNumber").asText()).startsWith("BKG-");
        assertThat(b.get("status").asText()).isEqualTo("BOOKING_REQUESTED");
        assertThat(b.get("deliveryDate").asText()).as("two days before surgery by default").isEqualTo(surgery.minusDays(2).toString());
        assertThat(b.get("reference").asText()).isEqualTo("Left side, 45mm screws");
        assertThat(b.get("patientName").asText()).isEqualTo("A. Patient");

        List<JsonNode> rs = list(b.get("reservations"));
        assertThat(rs).as("the two screw lines are one item").hasSize(3);
        assertThat(rs).allSatisfy(r -> {
            assertThat(r.get("reservationNumber").asText()).startsWith("RSV-");
            assertThat(r.get("stage").asText()).isEqualTo("BOOKED");
            assertThat(r.get("repStatus").asText()).isEqualTo("BOOKING_REQUESTED");
        });
        assertThat(rs).extracting(r -> r.get("itemKind").asText()).containsExactlyInAnyOrder("KIT", "IMPLANT", "INSTRUMENT");
        assertThat(rs).filteredOn(r -> r.get("itemKind").asText().equals("IMPLANT"))
                .singleElement().satisfies(r -> assertThat(r.get("quantity").asInt()).isEqualTo(10));

        JsonNode reservation = http.get(boss, "/api/cases/" + rs.get(0).get("id").asText()).expect(200).json();
        assertThat(reservation.at("/summary/bookingNumber").asText()).isEqualTo(b.get("bookingNumber").asText());
        assertThat(reservation.at("/summary/patientName").asText()).isEqualTo("A. Patient");
        assertThat(reservation.at("/summary/deliveryDate").asText()).isEqualTo(surgery.minusDays(2).toString());
        assertThat(reservation.get("notes").asText()).isEqualTo("Left side, 45mm screws");
    }

    @Test
    void deliveryDateFollowsTheCustomersLeadTimeAndCanBeOverridden() {
        assertThat(http.put(rep, "/api/settings/booking", Map.of("deliveryLeadDays", 5)).status()).as("reps cannot change it").isEqualTo(403);
        assertThat(http.put(boss, "/api/settings/booking", Map.of("deliveryLeadDays", 99)).status()).isEqualTo(400);
        http.put(boss, "/api/settings/booking", Map.of("deliveryLeadDays", 5)).expect(200);
        assertThat(http.get(rep, "/api/config").json().get("deliveryLeadDays").asInt()).isEqualTo(5);

        LocalDate surgery = LocalDate.now().plusDays(30);
        assertThat(book(rep, surgery, null, List.of(item("MATERIAL", "IMP-5005", 1))).get("deliveryDate").asText())
                .isEqualTo(surgery.minusDays(5).toString());
        assertThat(book(rep, surgery, surgery.minusDays(1), List.of(item("MATERIAL", "IMP-5005", 1))).get("deliveryDate").asText())
                .as("the rep may pick another date").isEqualTo(surgery.minusDays(1).toString());

        Map<String, Object> late = new HashMap<>(Map.of("hospitalId", "HOSP-01", "surgeonId", "SURG-01", "repId", "REP-01",
                "surgeryDate", surgery.toString(), "deliveryDate", surgery.plusDays(1).toString(),
                "items", List.of(item("MATERIAL", "IMP-5005", 1))));
        assertThat(http.post(rep, "/api/bookings", late).json().get("message").asText()).contains("after the surgery date");

        assertThat(list(http.get(admin, "/api/admin/audit?tenantId=" + tenant + "&action=BOOKING_SETTINGS_CHANGED").json())).hasSize(1);
        http.put(admin, "/api/admin/tenants/" + tenant + "/settings/booking", Map.of("deliveryLeadDays", 3)).expect(200);
        assertThat(http.get(boss, "/api/settings/booking").json().get("deliveryLeadDays").asInt()).isEqualTo(3);
    }

    @Test
    void theBookingStatusRollsUpFromItsReservations() {
        JsonNode b = book(rep, LocalDate.now().plusDays(10), null, List.of(item("MATERIAL", "IMP-5005", 2), item("MATERIAL", "IMP-5001", 2)));
        String id = b.get("id").asText();
        String first = b.at("/reservations/0/id").asText();
        String second = b.at("/reservations/1/id").asText();

        http.post(boss, "/api/cases/" + first + "/reserve", null).expect(200);
        JsonNode half = http.get(rep, "/api/bookings/" + id).json();
        assertThat(half.get("status").asText()).isEqualTo("BOOKING_REQUESTED");
        assertThat(list(half.get("reservations"))).extracting(r -> r.get("stageLabel").asText()).containsExactlyInAnyOrder("Reserved", "Booked");

        http.post(boss, "/api/cases/" + second + "/reserve", null).expect(200);
        assertThat(http.get(rep, "/api/bookings/" + id).json().get("statusLabel").asText()).isEqualTo("Reserved");

        http.post(boss, "/api/cases/" + first + "/demo/advance-to", Map.of("status", "AT_HOSPITAL")).expect(200);
        assertThat(http.get(rep, "/api/bookings/" + id).json().get("status").asText()).isEqualTo("RESERVED");
        http.post(boss, "/api/cases/" + second + "/demo/advance-to", Map.of("status", "AT_HOSPITAL")).expect(200);
        JsonNode done = http.get(rep, "/api/bookings/" + id).json();
        assertThat(done.get("status").asText()).isEqualTo("PROVISIONED");
        assertThat(list(done.get("reservations"))).allSatisfy(r -> {
            assertThat(r.get("stageLabel").asText()).isEqualTo("Shipped");
            assertThat(r.get("repStatusLabel").asText()).isEqualTo("Provisioned");
        });
        assertThat(done.get("cancellable").asBoolean()).isFalse();
        assertThat(http.post(rep, "/api/bookings/" + id + "/cancel", Map.of()).status()).isEqualTo(409);
    }

    @Test
    void cancellingABookingCancelsWhatHasNotShipped() {
        JsonNode b = book(rep, LocalDate.now().plusDays(12), null, List.of(item("MATERIAL", "IMP-5005", 2), item("MATERIAL", "IMP-5001", 2)));
        String id = b.get("id").asText();
        http.post(boss, "/api/cases/" + b.at("/reservations/0/id").asText() + "/reserve", null).expect(200);
        JsonNode cancelled = http.post(rep, "/api/bookings/" + id + "/cancel", Map.of("reason", "Surgery postponed")).expect(200).json();
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(list(cancelled.get("reservations"))).allSatisfy(r -> assertThat(r.get("stage").asText()).isEqualTo("CANCELLED"));
    }

    @Test
    void bookingsListIsPerCustomerAndValidated() {
        JsonNode b = book(rep, LocalDate.now().plusDays(15), null, List.of(item("MATERIAL", "IMP-5005", 1)));
        assertThat(list(http.get(rep, "/api/bookings").json())).extracting(x -> x.get("id").asText()).contains(b.get("id").asText());
        String other = http.login("demo.user", "demo123");
        assertThat(http.get(other, "/api/bookings/" + b.get("id").asText()).status()).isEqualTo(404);
        assertThat(list(http.get(other, "/api/bookings").json())).noneMatch(x -> x.get("id").asText().equals(b.get("id").asText()));
        assertThat(http.post(rep, "/api/bookings", Map.of("hospitalId", "HOSP-01", "surgeonId", "SURG-01", "repId", "REP-01",
                "surgeryDate", LocalDate.now().plusDays(3).toString(), "items", List.of())).status()).isEqualTo(400);
        assertThat(http.post(rep, "/api/bookings", Map.of("hospitalId", "NOPE", "surgeonId", "SURG-01", "repId", "REP-01",
                "surgeryDate", LocalDate.now().plusDays(3).toString(), "items", List.of(item("MATERIAL", "IMP-5005", 1)))).status()).isEqualTo(400);
    }
}
