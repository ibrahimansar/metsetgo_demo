package com.medsetgo;

import com.medsetgo.domain.model.BillableUsage;
import com.medsetgo.domain.model.CaseKit;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.InspectionLine;
import com.medsetgo.domain.model.PendingReservation;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.BillableUsageRepository;
import com.medsetgo.domain.repo.InspectionLineRepository;
import com.medsetgo.domain.repo.PendingReservationRepository;
import com.medsetgo.domain.service.AvailabilityService;
import com.medsetgo.domain.service.CaseService;
import com.medsetgo.domain.model.DemandRequest;
import com.medsetgo.domain.model.DemandStatus;
import com.medsetgo.domain.service.DemandService;
import com.medsetgo.domain.service.DemoControlService;
import com.medsetgo.domain.model.CaseItem;
import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.service.CaseService.ItemRequest;
import com.medsetgo.domain.service.MasterDataService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class CaseLifecycleTest {

    private static final String ACTOR = "test";

    @Autowired CaseService cases;
    @Autowired MasterDataService masterData;
    @Autowired AvailabilityService availability;
    @Autowired com.medsetgo.domain.service.LifecycleEngine lifecycle;
    @Autowired InspectionLineRepository inspectionLines;
    @Autowired com.medsetgo.domain.repo.SetBuildLineRepository buildLines;
    @Autowired PendingReservationRepository pendings;
    @Autowired BillableUsageRepository billables;
    @Autowired DemoControlService demo;
    @Autowired DemandService demands;

    private static ItemRequest kit(String kitTemplateId, int quantity) {
        return new ItemRequest(CaseItemType.KIT, kitTemplateId, quantity);
    }

    private static ItemRequest material(String materialId, int quantity) {
        return new ItemRequest(CaseItemType.MATERIAL, materialId, quantity);
    }

    private SurgicalCase book(int daysOut) {
        return cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_2", 1)), LocalDate.now().plusDays(daysOut), null, ACTOR);
    }

    @Test
    void bookingRejectsAnUnknownMaterial() {
        assertThatThrownBy(() -> cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(material("NOPE-999", 1)), LocalDate.now().plusDays(50), null, ACTOR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown material");
    }

    @Test
    void aBookingCanMixKitsAndLooseMaterials() {
        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_2", 1), material("IMP-6002", 12)),
                LocalDate.now().plusDays(51), null, ACTOR);

        assertThat(cases.items(c.getId()))
                .extracting(CaseItem::getItemType, CaseItem::getQuantity)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(CaseItemType.KIT, 1),
                        org.assertj.core.groups.Tuple.tuple(CaseItemType.MATERIAL, 12));

        // Only the kit becomes a tray; the loose material is just a line.
        assertThat(cases.trays(c.getId())).hasSize(1);
    }

    @Test
    void aMaterialsOnlyBookingNeedsNoTrayAndStillReachesDispatch() {
        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(material("IMP-5005", 24)), LocalDate.now().plusDays(52), null, ACTOR);

        assertThat(cases.trays(c.getId())).isEmpty();

        cases.reserve(c.getId(), ACTOR);
        cases.startSetBuild(c.getId(), ACTOR);

        // A loose line has no tray, and is critical because it was asked for by name.
        var lines = buildLines.findByCaseId(c.getId());
        assertThat(lines).singleElement().satisfies(l -> {
            assertThat(l.getCaseKitId()).isNull();
            assertThat(l.isCritical()).isTrue();
            assertThat(l.getExpectedQuantity()).isEqualTo(24);
        });

        cases.autoPick(c.getId());
        cases.completeSetBuild(c.getId(), ACTOR);
        assertThat(cases.dispatch(c.getId(), ACTOR).getGoodsIssueDocument()).isNotBlank();
    }

    @Test
    void aCaseCanTakeSeveralTraysOfSeveralTemplates() {
        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_1", 2), kit("SP_3", 1)),
                LocalDate.now().plusDays(60), null, ACTOR);

        assertThat(cases.trays(c.getId()))
                .extracting(CaseKit::label)
                .containsExactly("SP_1 #1", "SP_1 #2", "SP_3 #1");

        cases.reserve(c.getId(), ACTOR);

        List<CaseKit> trays = cases.trays(c.getId());
        assertThat(trays).allMatch(CaseKit::isAssigned);
        // Two trays of the same template must never be the same physical tray.
        assertThat(trays).extracting(CaseKit::getKitInstanceId).doesNotHaveDuplicates();
    }

    @Test
    void duplicateKitLinesAreMergedRatherThanDuplicated() {
        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_1", 1), kit("SP_1", 2)),
                LocalDate.now().plusDays(61), null, ACTOR);

        assertThat(cases.trays(c.getId())).hasSize(3);
    }

    @Test
    void aBookingNeedsAtLeastOneItem() {
        assertThatThrownBy(() -> cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(), LocalDate.now().plusDays(62), null, ACTOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least one item");
    }

    @Test
    void setBuildCoversEveryTrayOnTheCase() {
        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_1", 2)), LocalDate.now().plusDays(63), null, ACTOR);
        cases.reserve(c.getId(), ACTOR);
        cases.startSetBuild(c.getId(), ACTOR);

        List<CaseKit> trays = cases.trays(c.getId());
        var lines = buildLines.findByCaseId(c.getId());

        // Each tray gets its own copy of the BOM; they are picked separately.
        assertThat(lines).hasSize(trays.size() * 14);
        assertThat(lines).extracting(com.medsetgo.domain.model.SetBuildLine::getCaseKitId)
                .containsOnly(trays.get(0).getId(), trays.get(1).getId());
    }

    @Test
    void advancingReplaysTheRealLifecycleRatherThanFakingIt() {
        SurgicalCase c = book(70);

        SurgicalCase advanced = demo.advanceTo(c.getId(), CaseStatus.INVOICED, ACTOR);

        assertThat(advanced.getStatus()).isEqualTo(CaseStatus.INVOICED);
        // A forced label would leave these empty; a replay fills them in.
        assertThat(advanced.getGoodsIssueDocument()).isNotBlank();
        assertThat(advanced.getBillingDocument()).isNotBlank();
        assertThat(cases.trays(c.getId())).allMatch(CaseKit::isAssigned);
        assertThat(billables.findByCaseId(c.getId())).isNotEmpty();
        assertThat(lifecycle.timeline(c.getId()))
                .extracting(com.medsetgo.domain.model.CaseEvent::getType)
                .contains("KITS_RESERVED", "DISPATCHED", "INSPECTION_PASSED", "INVOICED");
    }

    @Test
    void advancingToPendingResolutionLeavesSomethingUnreconciled() {
        SurgicalCase c = book(71);

        SurgicalCase advanced = demo.advanceTo(c.getId(), CaseStatus.PENDING_RESOLUTION, ACTOR);

        assertThat(advanced.getStatus()).isEqualTo(CaseStatus.PENDING_RESOLUTION);
        assertThat(pendings.findByCaseId(c.getId())).isNotEmpty();
    }

    @Test
    void advancingRefusesATargetItCannotReachForwards() {
        SurgicalCase c = book(72);
        demo.advanceTo(c.getId(), CaseStatus.CLOSED, ACTOR);

        assertThatThrownBy(() -> demo.advanceTo(c.getId(), CaseStatus.BOOKED, ACTOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("force it instead");
    }

    @Test
    void forcingJumpsAnywhereAndSaysSoInTheTimeline() {
        SurgicalCase c = book(73);

        SurgicalCase forced = demo.forceStatus(c.getId(), CaseStatus.AT_HOSPITAL, ACTOR);
        assertThat(forced.getStatus()).isEqualTo(CaseStatus.AT_HOSPITAL);

        // Backwards is allowed too; that is the point of the escape hatch.
        assertThat(demo.forceStatus(c.getId(), CaseStatus.BOOKED, ACTOR).getStatus())
                .isEqualTo(CaseStatus.BOOKED);

        assertThat(lifecycle.timeline(c.getId()))
                .extracting(com.medsetgo.domain.model.CaseEvent::getType)
                .contains("STATUS_OVERRIDDEN");
    }

    @Test
    void illegalTransitionsAreRejected() {
        SurgicalCase c = book(40);

        assertThatThrownBy(() -> cases.dispatch(c.getId(), ACTOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Illegal transition");
    }

    @Test
    void criticalShortagesBlockSetBuildCompletion() {
        SurgicalCase c = book(41);
        cases.reserve(c.getId(), ACTOR);
        cases.startSetBuild(c.getId(), ACTOR);

        assertThatThrownBy(() -> cases.completeSetBuild(c.getId(), ACTOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Critical lines are short");
    }

    @Test
    void reservingBlocksTheKitForTheWholeTurnaroundWindow() {
        SurgicalCase first = book(42);
        cases.reserve(first.getId(), ACTOR);

        var template = masterData.requireKitTemplate("SP_2");
        var options = availability.availability("SP_2", first.getSurgeryDate(), template.turnaroundDays());

        String assignedInstance = cases.trays(first.getId()).get(0).getKitInstanceId();
        var reserved = options.stream()
                .filter(o -> o.kitInstanceId().equals(assignedInstance))
                .findFirst()
                .orElseThrow();

        assertThat(reserved.available()).isFalse();
        assertThat(reserved.blockingCaseId()).isEqualTo(first.getId());
    }

    @Test
    void implantsThatDidNotComeBackAreConsumedNotMissing() {
        SurgicalCase c = book(97);
        cases.reserve(c.getId(), ACTOR);
        cases.startSetBuild(c.getId(), ACTOR);
        cases.autoPick(c.getId());
        cases.completeSetBuild(c.getId(), ACTOR);
        cases.dispatch(c.getId(), ACTOR);
        cases.markDelivered(c.getId(), ACTOR);
        cases.receiveReturn(c.getId(), ACTOR);
        cases.startInspection(c.getId(), ACTOR);

        // Before anyone counts, no implant has come back: all of them read as consumed, none as missing.
        InspectionLine screws = line(c, "IMP-6002");
        assertThat(screws.getConsumedQuantity()).isEqualTo(screws.getDispatchedQuantity());
        assertThat(screws.getMissingQuantity()).isZero();

        // 12 screws out, 7 back, 1 back damaged: 4 were fitted. The consumed count sent is ignored.
        InspectionLine counted = cases.updateInspectionLine(screws.getId(), 7, 99, 1);
        assertThat(counted.getConsumedQuantity()).isEqualTo(screws.getDispatchedQuantity() - 8);
        assertThat(counted.getMissingQuantity()).isZero();
        assertThatThrownBy(() -> cases.updateInspectionLine(screws.getId(), 12, 0, 1))
                .hasMessageContaining("more than the 12 dispatched");

        InspectionLine plates = line(c, "IMP-6001");
        cases.updateInspectionLine(plates.getId(), 0, 0, 0);

        cases.completeInspection(c.getId(), ACTOR);
        List<PendingReservation> raised = pendings.findByCaseId(c.getId());
        assertThat(raised).as("the damaged screw is a discrepancy; the unreturned ones are not")
                .singleElement().satisfies(p -> {
                    assertThat(p.getMaterialId()).isEqualTo("IMP-6002");
                    assertThat(p.getReason()).isEqualTo(PendingReservation.Reason.DAMAGED);
                    assertThat(p.getQuantity()).isEqualTo(1);
                });
        assertThat(billables.findByCaseId(c.getId()))
                .filteredOn(b -> b.getKind() == BillableUsage.Kind.IMPLANT_CONSUMED)
                .extracting(BillableUsage::getMaterialId, BillableUsage::getQuantity)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("IMP-6002", screws.getDispatchedQuantity() - 8),
                        org.assertj.core.groups.Tuple.tuple("IMP-6001", plates.getDispatchedQuantity()));
    }

    @Test
    void unexplainedLinesOpenPendingReservationsAndHoldTheCase() {
        SurgicalCase c = book(43);
        cases.reserve(c.getId(), ACTOR);
        cases.startSetBuild(c.getId(), ACTOR);
        cases.autoPick(c.getId());
        cases.completeSetBuild(c.getId(), ACTOR);
        cases.dispatch(c.getId(), ACTOR);
        cases.markDelivered(c.getId(), ACTOR);
        cases.receiveReturn(c.getId(), ACTOR);
        cases.startInspection(c.getId(), ACTOR);

        // One plate fitted, the rest back; a reduction forceps never came back.
        InspectionLine plates = line(c, "IMP-6001");
        cases.updateInspectionLine(plates.getId(), plates.getDispatchedQuantity() - 1, 0, 0);
        InspectionLine screws = line(c, "IMP-6002");
        cases.updateInspectionLine(screws.getId(), screws.getDispatchedQuantity(), 0, 0);
        InspectionLine forceps = line(c, "INS-2002");
        cases.updateInspectionLine(forceps.getId(), forceps.getDispatchedQuantity() - 1, 0, 0);

        SurgicalCase afterInspection = cases.completeInspection(c.getId(), ACTOR);
        assertThat(afterInspection.getStatus()).isEqualTo(CaseStatus.PENDING_RESOLUTION);

        List<PendingReservation> raised = pendings.findByCaseId(c.getId());
        assertThat(raised).singleElement()
                .satisfies(p -> {
                    assertThat(p.getMaterialId()).isEqualTo("INS-2002");
                    assertThat(p.getQuantity()).isEqualTo(1);
                    assertThat(p.getReason()).isEqualTo(PendingReservation.Reason.MISSING);
                });

        // Invoicing is unreachable while the hospital still owes an answer.
        assertThatThrownBy(() -> cases.invoice(c.getId(), ACTOR))
                .isInstanceOf(IllegalStateException.class);

        cases.respondToPending(raised.get(0).getId(), PendingReservation.HospitalResponse.LOST,
                "Not traceable after the case", ACTOR);

        assertThat(cases.require(c.getId()).getStatus()).isEqualTo(CaseStatus.INSPECTED);

        List<BillableUsage> usage = billables.findByCaseId(c.getId());
        assertThat(usage).extracting(BillableUsage::getKind)
                .containsExactlyInAnyOrder(
                        BillableUsage.Kind.IMPLANT_CONSUMED,
                        BillableUsage.Kind.MISSING_CHARGE);

        SurgicalCase invoiced = cases.invoice(c.getId(), ACTOR);
        assertThat(invoiced.getStatus()).isEqualTo(CaseStatus.INVOICED);
        assertThat(invoiced.getBillingDocument()).isNotBlank();
        assertThat(usage.stream().map(BillableUsage::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isGreaterThan(BigDecimal.ZERO);
    }

    private InspectionLine line(SurgicalCase c, String materialId) {
        return inspectionLines.findByCaseId(c.getId()).stream()
                .filter(l -> l.getMaterialId().equals(materialId))
                .findFirst()
                .orElseThrow();
    }

    // ----------------------------------------------------- on-demand supply

    @Test
    void aShortKitLineIsBookedAnywayAndOrderedFromTheWarehouse() {
        LocalDate date = LocalDate.now().plusDays(40);
        int free = availability.freeUnits(CaseItemType.KIT, "SP_2", date);

        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_2", free + 2)), date, null, ACTOR);

        assertThat(c.getStatus()).isEqualTo(CaseStatus.BOOKED);

        List<DemandRequest> raised = demands.forCase(c.getId());
        assertThat(raised).hasSize(1);
        assertThat(raised.get(0).getShortQuantity()).isEqualTo(2);
        assertThat(raised.get(0).getOrderedQuantity()).isEqualTo(free + 2);
        assertThat(raised.get(0).getStatus()).isEqualTo(DemandStatus.REQUESTED);
    }

    @Test
    void nothingIsOrderedWhenEveryLineIsCovered() {
        SurgicalCase c = book(97);
        assertThat(demands.forCase(c.getId())).isEmpty();
    }

    @Test
    void makingTheKitReadyReservesTheCaseWithoutBeingAsked() {
        LocalDate date = LocalDate.now().plusDays(48);
        int free = availability.freeUnits(CaseItemType.KIT, "SP_3", date);

        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_3", free + 1)), date, null, ACTOR);

        assertThatThrownBy(() -> cases.reserve(c.getId(), ACTOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("open order");

        DemandRequest demand = demands.forCase(c.getId()).get(0);
        demands.acknowledge(demand.getId(), "warehouse");
        DemandRequest ready = demands.markReady(demand.getId(), "Tray built", "warehouse");

        assertThat(ready.getStatus()).isEqualTo(DemandStatus.READY);
        assertThat(ready.getFulfilmentReference()).contains("SP_3-");

        // Nobody pressed reserve: the warehouse finishing is what holds the trays.
        assertThat(cases.require(c.getId()).getStatus()).isEqualTo(CaseStatus.RESERVED);
        assertThat(cases.trays(c.getId())).allMatch(CaseKit::isAssigned);
        assertThat(lifecycle.timeline(c.getId()))
                .filteredOn(e -> "KITS_RESERVED".equals(e.getType()))
                .extracting(e -> e.getActor())
                .containsExactly("auto-reserve");
    }

    @Test
    void aCaseIsNotReservedWhileAnythingIsStillOutstanding() {
        LocalDate date = LocalDate.now().plusDays(64);
        int freeTrays = availability.freeUnits(CaseItemType.KIT, "SP_3", date);
        int freeStock = availability.freeUnits(CaseItemType.MATERIAL, "IMP-7001", date);

        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_3", freeTrays + 1), material("IMP-7001", freeStock + 3)),
                date, null, ACTOR);

        List<DemandRequest> raised = demands.forCase(c.getId());
        assertThat(raised).hasSize(2);

        demands.markReady(raised.get(0).getId(), null, "warehouse");
        assertThat(cases.require(c.getId()).getStatus()).isEqualTo(CaseStatus.BOOKED);

        demands.markReady(raised.get(1).getId(), null, "warehouse");
        assertThat(cases.require(c.getId()).getStatus()).isEqualTo(CaseStatus.RESERVED);
    }

    @Test
    void aRefusedLineLeavesTheCaseBookedEvenIfTheRestIsReady() {
        LocalDate date = LocalDate.now().plusDays(68);
        int freeTrays = availability.freeUnits(CaseItemType.KIT, "SP_1", date);
        int freeStock = availability.freeUnits(CaseItemType.MATERIAL, "IMP-7001", date);

        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("SP_1", freeTrays + 1), material("IMP-7001", freeStock + 2)),
                date, null, ACTOR);

        for (DemandRequest demand : demands.forCase(c.getId())) {
            if (demand.getItemType() == CaseItemType.KIT) {
                demands.reject(demand.getId(), "Nothing in the network that week", "warehouse");
            } else {
                demands.markReady(demand.getId(), null, "warehouse");
            }
        }

        assertThat(cases.require(c.getId()).getStatus()).isEqualTo(CaseStatus.BOOKED);
    }

    @Test
    void makingAMaterialReadyPostsAGoodsReceiptAndStockCatchesUp() {
        LocalDate date = LocalDate.now().plusDays(52);
        int free = availability.freeUnits(CaseItemType.MATERIAL, "IMP-7002", date);

        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(material("IMP-7002", free + 5)), date, null, ACTOR);

        DemandRequest demand = demands.forCase(c.getId()).get(0);
        assertThat(demand.getShortQuantity()).isEqualTo(5);

        DemandRequest ready = demands.markReady(demand.getId(), null, "warehouse");

        assertThat(ready.getFulfilmentReference()).startsWith("Goods receipt");
        assertThat(availability.freeUnits(CaseItemType.MATERIAL, "IMP-7002", date))
                .isEqualTo(free + 5);
    }

    @Test
    void aDemandIsRefusedOnlyWithAReasonAndOnlyOnce() {
        LocalDate date = LocalDate.now().plusDays(56);
        int free = availability.freeUnits(CaseItemType.KIT, "KN_1", date);

        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("KN_1", free + 1)), date, null, ACTOR);
        DemandRequest demand = demands.forCase(c.getId()).get(0);

        assertThatThrownBy(() -> demands.reject(demand.getId(), "  ", "warehouse"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reason");

        demands.reject(demand.getId(), "Six week lead time", "warehouse");

        assertThatThrownBy(() -> demands.markReady(demand.getId(), null, "warehouse"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already");
    }

    @Test
    void workingADemandIsWrittenToTheCaseTimeline() {
        LocalDate date = LocalDate.now().plusDays(60);
        int free = availability.freeUnits(CaseItemType.KIT, "TR_1", date);

        SurgicalCase c = cases.book("HOSP-01", "SURG-01", "REP-01",
                List.of(kit("TR_1", free + 1)), date, null, ACTOR);
        DemandRequest demand = demands.forCase(c.getId()).get(0);
        demands.markReady(demand.getId(), "Built from spares", "warehouse");

        assertThat(lifecycle.timeline(c.getId()))
                .extracting(e -> e.getType())
                .contains("DEMAND_RAISED", "DEMAND_READY");
    }
}
