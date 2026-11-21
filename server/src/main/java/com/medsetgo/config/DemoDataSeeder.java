package com.medsetgo.config;

import com.medsetgo.domain.model.InspectionLine;
import com.medsetgo.domain.model.KitInstance;
import com.medsetgo.domain.model.PendingReservation;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.InspectionLineRepository;
import com.medsetgo.domain.repo.KitInstanceRepository;
import com.medsetgo.domain.service.CaseService;
import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.service.CaseService.ItemRequest;
import com.medsetgo.domain.service.MasterDataService;
import com.medsetgo.integration.model.KitTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds a board that already has cases at every stage, so the demo opens on a
 * working warehouse rather than an empty table. Cases are driven through the
 * real services, which means the timelines and events are genuine.
 */
@Component
@org.springframework.core.annotation.Order(2)
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final String ACTOR = "seed";

    private final KitInstanceRepository kits;
    private final InspectionLineRepository inspectionLines;
    private final CaseService cases;
    private final MasterDataService masterData;
    private final com.medsetgo.booking.BookingService bookings;

    public DemoDataSeeder(KitInstanceRepository kits, InspectionLineRepository inspectionLines,
                          CaseService cases, MasterDataService masterData,
                          com.medsetgo.booking.BookingService bookings) {
        this.kits = kits;
        this.inspectionLines = inspectionLines;
        this.cases = cases;
        this.masterData = masterData;
        this.bookings = bookings;
    }

    @Override
    public void run(ApplicationArguments args) {
        com.medsetgo.tenant.TenantContext.runAs(TenantSeeder.DEMO, () -> {
            if (kits.count() > 0) {
                return;
            }
            seedKitInstances();
            seedCases();
            log.info("Demo data seeded: {} kit instances", kits.count());
        });
    }

    private void seedKitInstances() {
        List<KitInstance> instances = new ArrayList<>();
        for (KitTemplate template : masterData.kitTemplates()) {
            int copies = switch (template.id()) {
                case "SP_1" -> 4;
                case "KN_1" -> 3;
                default -> 3;
            };
            for (int i = 1; i <= copies; i++) {
                instances.add(new KitInstance(
                        "%s-%03d".formatted(template.id(), i),
                        template.id(),
                        template.name(),
                        i % 3 == 0 ? "WH-NORTH" : "WH-SOUTH",
                        template.turnaroundDays()));
            }
        }
        kits.saveAll(instances);
    }

    /**
     * Seeded in surgery-date order on purpose. A kit instance carries one
     * physical status, so replaying history out of order would leave a kit that
     * is out on delivery claiming to be in the inspection bay.
     */
    private void seedCases() {
        LocalDate today = LocalDate.now();

        // --- history -------------------------------------------------------

        // Clean case: inspected, invoiced, closed.
        SurgicalCase closed = booking("HOSP-02", "SURG-03", "REP-02", "A. Raman", List.of(kit("SP_2", 1)), today.minusDays(11), null).get(0);
        drive(closed);
        cases.receiveReturn(closed.getId(), ACTOR);
        cases.startInspection(closed.getId(), ACTOR);
        consume(closed, "IMP-6001", 1);
        consume(closed, "IMP-6002", 4);
        cases.completeInspection(closed.getId(), ACTOR);
        cases.invoice(closed.getId(), ACTOR);
        cases.close(closed.getId(), ACTOR);

        // The interesting one: discrepancies open against the hospital.
        SurgicalCase disputed = booking("HOSP-03", "SURG-04", "REP-01", "S. Iyer", List.of(kit("TR_1", 1)), today.minusDays(7), null).get(0);
        drive(disputed);
        cases.receiveReturn(disputed.getId(), ACTOR);
        cases.startInspection(disputed.getId(), ACTOR);
        consume(disputed, "IMP-8001", 1);
        consume(disputed, "IMP-8002", 4);
        // An instrument never came back, and another came back damaged. (Unreturned
        // implants are not a discrepancy: they were fitted, so they are simply consumed.)
        shortReturn(disputed, "INS-4001", 1, 0);
        shortReturn(disputed, "INS-4002", 0, 1);
        cases.completeInspection(disputed.getId(), ACTOR);

        // Back at the warehouse, inspection not started.
        SurgicalCase returned = booking("HOSP-01", "SURG-01", "REP-01", "K. Reddy", List.of(kit("SP_1", 1)), today.minusDays(4), null).get(0);
        drive(returned);
        cases.receiveReturn(returned.getId(), ACTOR);

        // --- in flight -----------------------------------------------------

        // Delivered, surgery tomorrow.
        SurgicalCase atHospital = booking("HOSP-03", "SURG-04", "REP-01", "M. Thomas", List.of(kit("KN_1", 1)), today.plusDays(1), "Left side.").get(0);
        drive(atHospital);

        // On its way to the hospital.
        SurgicalCase dispatched = booking("HOSP-02", "SURG-03", "REP-02", "R. Gupta", List.of(kit("SP_1", 1)), today.plusDays(2), null).get(0);
        cases.reserve(dispatched.getId(), ACTOR);
        cases.startSetBuild(dispatched.getId(), ACTOR);
        cases.autoPick(dispatched.getId());
        cases.completeSetBuild(dispatched.getId(), ACTOR);
        cases.dispatch(dispatched.getId(), ACTOR);

        // Built and waiting for the carrier.
        SurgicalCase ready = booking("HOSP-01", "SURG-02", "REP-01", "P. Nair", List.of(kit("SP_2", 1)), today.plusDays(3), null).get(0);
        cases.reserve(ready.getId(), ACTOR);
        cases.startSetBuild(ready.getId(), ACTOR);
        cases.autoPick(ready.getId());
        cases.completeSetBuild(ready.getId(), ACTOR);

        // Mid set build, nothing picked yet.
        SurgicalCase building = booking("HOSP-03", "SURG-04", "REP-01", "V. Menon", List.of(kit("TR_1", 1)), today.plusDays(5), null).get(0);
        cases.reserve(building.getId(), ACTOR);
        cases.startSetBuild(building.getId(), ACTOR);

        // Loose materials only: a top-up order with no tray at all.
        // Two items, so two reservations: each one is prepared on its own.
        for (SurgicalCase topUp : booking("HOSP-01", "SURG-02", "REP-01", "L. Das", List.of(material("IMP-5005", 24), material("IMP-5001", 6)), today.plusDays(7), "Consignment top-up, no instruments needed.")) {
            cases.reserve(topUp.getId(), ACTOR);
            cases.startSetBuild(topUp.getId(), ACTOR);
            cases.autoPick(topUp.getId());
            cases.completeSetBuild(topUp.getId(), ACTOR);
        }

        // Reserved, waiting for the warehouse.
        SurgicalCase reserved = booking("HOSP-02", "SURG-03", "REP-02", "T. Joseph", List.of(kit("KN_1", 1)), today.plusDays(9), "Right side.").get(0);
        cases.reserve(reserved.getId(), ACTOR);

        // Just booked, nothing reserved yet.
        // Long construct: two fixation sets plus an overflow implant caddy.
        booking("HOSP-01", "SURG-01", "REP-01", "N. Pillai", List.of(kit("SP_1", 2), kit("SP_3", 1), material("IMP-5002", 12)), today.plusDays(12), "Surgeon requests 45mm screws in the tray.").get(0);

        // Booked beyond what exists, on purpose: more cervical plating sets than
        // were ever built and more cages than stock holds. The hospital would not
        // move the date, so the booking stands and the warehouse is handed the
        // shortfall as an on-demand order.
        booking("HOSP-02", "SURG-03", "REP-02", "D. Rao", List.of(kit("SP_2", 4), material("IMP-7001", 40)), today.plusDays(14), "Teaching list, four tables running in parallel.").get(0);
    }


    /** Places a real booking (one reservation per item) and hands back its reservations. */
    private List<SurgicalCase> booking(String hospital, String surgeon, String rep, String patient,
                                       List<ItemRequest> items, LocalDate surgery, String reference) {
        com.medsetgo.booking.BookingService.BookingView v = bookings.create(new com.medsetgo.booking.BookingService.BookingRequest(
                hospital, surgeon, rep, patient, null, reference, surgery, null,
                items.stream().map(i -> new com.medsetgo.booking.BookingService.Line(i.itemType(), i.itemId(), i.quantity())).toList()),
                ACTOR);
        return v.reservations().stream().map(l -> cases.require(l.id())).toList();
    }

    private static ItemRequest kit(String kitTemplateId, int quantity) {
        return new ItemRequest(CaseItemType.KIT, kitTemplateId, quantity);
    }

    private static ItemRequest material(String materialId, int quantity) {
        return new ItemRequest(CaseItemType.MATERIAL, materialId, quantity);
    }

    /** Booking through to delivery, used for the cases that start life mid-lifecycle. */
    private void drive(SurgicalCase c) {
        cases.reserve(c.getId(), ACTOR);
        cases.startSetBuild(c.getId(), ACTOR);
        cases.autoPick(c.getId());
        cases.completeSetBuild(c.getId(), ACTOR);
        cases.dispatch(c.getId(), ACTOR);
        cases.markDelivered(c.getId(), ACTOR);
    }

    private void consume(SurgicalCase c, String materialId, int quantity) {
        line(c, materialId).ifPresent(l -> cases.updateInspectionLine(
                l.getId(),
                Math.max(0, l.getDispatchedQuantity() - quantity),
                quantity,
                l.getDamagedQuantity()));
    }

    /** Leaves a gap the inspector cannot explain, which opens a pending reservation. */
    private void shortReturn(SurgicalCase c, String materialId, int missing, int damaged) {
        line(c, materialId).ifPresent(l -> cases.updateInspectionLine(
                l.getId(),
                Math.max(0, l.getDispatchedQuantity() - l.getConsumedQuantity() - missing - damaged),
                l.getConsumedQuantity(),
                damaged));
    }

    private java.util.Optional<InspectionLine> line(SurgicalCase c, String materialId) {
        return inspectionLines.findByCaseId(c.getId()).stream()
                .filter(l -> l.getMaterialId().equals(materialId))
                .findFirst();
    }
}
