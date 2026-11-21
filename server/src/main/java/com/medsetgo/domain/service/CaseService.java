package com.medsetgo.domain.service;

import com.medsetgo.domain.model.BillableUsage;
import com.medsetgo.domain.model.CaseItem;
import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.model.CaseKit;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.InspectionLine;
import com.medsetgo.domain.model.KitInstance;
import com.medsetgo.domain.model.KitInstanceStatus;
import com.medsetgo.domain.model.PendingReservation;
import com.medsetgo.domain.model.Reservation;
import com.medsetgo.domain.model.SetBuildLine;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.BillableUsageRepository;
import com.medsetgo.domain.repo.CaseItemRepository;
import com.medsetgo.domain.repo.CaseKitRepository;
import com.medsetgo.domain.repo.InspectionLineRepository;
import com.medsetgo.domain.repo.KitInstanceRepository;
import com.medsetgo.domain.repo.PendingReservationRepository;
import com.medsetgo.domain.repo.ReservationRepository;
import com.medsetgo.domain.repo.SetBuildLineRepository;
import com.medsetgo.domain.repo.SurgicalCaseRepository;
import com.medsetgo.integration.model.BillingRequest;
import com.medsetgo.integration.model.BillingResult;
import com.medsetgo.integration.model.GoodsMovementRequest;
import com.medsetgo.integration.model.GoodsMovementResult;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.model.MaterialType;
import com.medsetgo.integration.model.PartnerRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Drives a surgical case through the lifecycle. Every stage either changes
 * state we own, or delegates to a port for state somebody else owns.
 */
@Service
public class CaseService {

    /** A sanity ceiling; nobody books fifty trays for one surgery by accident. */
    private static final int MAX_TRAYS_PER_TEMPLATE = 20;

    private final com.medsetgo.currency.CurrencyService currency;
    private final SurgicalCaseRepository cases;
    private final CaseItemRepository caseItems;
    private final CaseKitRepository caseKits;
    private final KitInstanceRepository kits;
    private final ReservationRepository reservations;
    private final SetBuildLineRepository buildLines;
    private final InspectionLineRepository inspectionLines;
    private final PendingReservationRepository pendings;
    private final BillableUsageRepository billables;
    private final LifecycleEngine lifecycle;
    private final AvailabilityService availability;
    private final MasterDataService masterData;
    private final DemandService demands;

    public CaseService(SurgicalCaseRepository cases, CaseItemRepository caseItems,
                       CaseKitRepository caseKits, KitInstanceRepository kits,
                       ReservationRepository reservations, SetBuildLineRepository buildLines,
                       InspectionLineRepository inspectionLines, PendingReservationRepository pendings,
                       BillableUsageRepository billables, LifecycleEngine lifecycle,
                       AvailabilityService availability, MasterDataService masterData,
                       DemandService demands,
                       com.medsetgo.currency.CurrencyService currency) {
        this.currency = currency;
        this.cases = cases;
        this.caseItems = caseItems;
        this.caseKits = caseKits;
        this.kits = kits;
        this.reservations = reservations;
        this.buildLines = buildLines;
        this.inspectionLines = inspectionLines;
        this.pendings = pendings;
        this.billables = billables;
        this.lifecycle = lifecycle;
        this.availability = availability;
        this.masterData = masterData;
        this.demands = demands;
    }

    /** One ordered line: a kit template or a loose material, and how many. */
    public record ItemRequest(CaseItemType itemType, String itemId, int quantity) {
    }

    // ---------------------------------------------------------------- booking

    @Transactional
    public SurgicalCase book(String hospitalId, String surgeonId, String repId,
                             List<ItemRequest> requestedItems,
                             LocalDate surgeryDate, String notes, String actor) {
        return book(hospitalId, surgeonId, repId, requestedItems, surgeryDate, notes, actor, null);
    }

    /** One reservation; when {@code booking} is given it fulfils one item of that booking. */
    @Transactional
    public SurgicalCase book(String hospitalId, String surgeonId, String repId,
                             List<ItemRequest> requestedItems,
                             LocalDate surgeryDate, String notes, String actor,
                             com.medsetgo.booking.Booking booking) {
        PartnerRef hospital = masterData.requirePartner(hospitalId);
        PartnerRef surgeon = masterData.requirePartner(surgeonId);
        PartnerRef rep = masterData.requirePartner(repId);

        Map<ItemKey, Integer> quantities = normalise(requestedItems);

        SurgicalCase surgicalCase = new SurgicalCase(
                nextCaseNumber(), hospital.id(), hospital.name(), surgeon.id(), surgeon.name(),
                rep.id(), rep.name(), surgeryDate, notes);
        surgicalCase.setBookedBy(actor);
        if (booking != null) surgicalCase.belongsTo(booking);
        cases.save(surgicalCase);

        List<CaseItem> items = new ArrayList<>();
        List<CaseKit> trays = new ArrayList<>();

        quantities.forEach((key, quantity) -> {
            if (key.itemType() == CaseItemType.KIT) {
                KitTemplate template = masterData.requireKitTemplate(key.itemId());
                items.add(new CaseItem(surgicalCase.getId(), CaseItemType.KIT,
                        template.id(), template.name(), quantity).kind("KIT"));

                // A kit is only ordered once but fulfilled tray by tray.
                for (int sequence = 1; sequence <= quantity; sequence++) {
                    trays.add(new CaseKit(surgicalCase.getId(), template.id(), template.name(), sequence));
                }
            } else {
                MaterialRef material = masterData.material(key.itemId())
                        .orElseThrow(() -> new IllegalArgumentException("Unknown material: " + key.itemId()));
                items.add(new CaseItem(surgicalCase.getId(), CaseItemType.MATERIAL,
                        material.id(), material.name(), quantity).kind(material.type().name()));
            }
        });

        caseItems.saveAll(items);
        caseKits.saveAll(trays);

        lifecycle.record(surgicalCase, "CASE_BOOKED", null, CaseStatus.BOOKED, actor,
                booking == null
                        ? "Booked %s at %s on %s".formatted(describe(items), hospital.name(), surgeryDate)
                        : "Reservation for %s, booking %s at %s, surgery %s".formatted(describe(items),
                                booking.getBookingNumber(), hospital.name(), surgeryDate));

        // Short lines do not refuse the booking, they order the shortfall from
        // the warehouse. Raised here, inside the same transaction as the case,
        // so no case can exist with its shortfalls unrecorded.
        demands.raiseFor(surgicalCase, items, actor);

        return surgicalCase;
    }

    private record ItemKey(CaseItemType itemType, String itemId) {
    }

    /** Merges duplicate lines and rejects nonsense quantities before anything is written. */
    private Map<ItemKey, Integer> normalise(List<ItemRequest> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new IllegalStateException("A booking needs at least one item");
        }
        Map<ItemKey, Integer> quantities = new LinkedHashMap<>();
        for (ItemRequest request : requested) {
            if (request.itemId() == null || request.itemId().isBlank()) {
                throw new IllegalStateException("Every line needs an item");
            }
            if (request.quantity() < 1) {
                throw new IllegalStateException(
                        "Quantity for %s must be at least 1".formatted(request.itemId()));
            }
            quantities.merge(new ItemKey(request.itemType(), request.itemId()),
                    request.quantity(), Integer::sum);
        }
        quantities.forEach((key, quantity) -> {
            if (key.itemType() == CaseItemType.KIT && quantity > MAX_TRAYS_PER_TEMPLATE) {
                throw new IllegalStateException(
                        "Cannot book %d trays of %s on one case".formatted(quantity, key.itemId()));
            }
        });
        return quantities;
    }

    private String describe(List<CaseItem> items) {
        return items.stream()
                .map(i -> "%d x %s".formatted(i.getQuantity(), i.getItemName()))
                .reduce((a, b) -> a + ", " + b)
                .orElse("nothing");
    }

    private String nextCaseNumber() {
        int year = Year.now().getValue();
        long count = cases.count() + 1;
        String candidate = "RSV-%d-%04d".formatted(year, count);
        while (cases.existsByCaseNumber(candidate)) {
            count++;
            candidate = "RSV-%d-%04d".formatted(year, count);
        }
        return candidate;
    }

    // ------------------------------------------------------------ reservation

    /**
     * Reserves every tray the case still needs. All or nothing: a case half
     * reserved is a case the warehouse cannot act on, so a shortage on the
     * second tray rolls the first one back too.
     */
    @Transactional
    public SurgicalCase reserve(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        List<CaseKit> trays = trays(caseId);

        List<String> assigned = new ArrayList<>();
        for (CaseKit tray : trays) {
            if (tray.isAssigned()) {
                continue;
            }
            KitTemplate template = masterData.requireKitTemplate(tray.getKitTemplateId());

            var free = availability.firstAvailable(
                            template.id(), surgicalCase.getSurgeryDate(), template.turnaroundDays())
                    .orElseThrow(() -> new IllegalStateException(shortageMessage(surgicalCase, template, trays)));

            KitInstance instance = kits.findById(free.kitInstanceId()).orElseThrow();
            tray.assign(instance);
            caseKits.save(tray);

            // Saved immediately so the next tray's availability check sees this
            // one taken and cannot hand out the same tray twice.
            reservations.save(new Reservation(
                    surgicalCase.getId(), instance.getId(),
                    availability.blockedFrom(surgicalCase.getSurgeryDate()),
                    availability.blockedTo(surgicalCase.getSurgeryDate(), template.turnaroundDays())));

            assigned.add("%s -> %s".formatted(tray.label(), instance.getSerialNumber()));
        }

        if (trays.isEmpty()) {
            // Loose materials are picked from mirrored stock; there is no
            // physical tray of ours to hold for the window.
            lifecycle.transition(surgicalCase, CaseStatus.RESERVED, "KITS_RESERVED", actor,
                    "No trays required; loose materials only");
            return surgicalCase;
        }

        if (assigned.isEmpty()) {
            throw new IllegalStateException("Every tray on this case is already reserved");
        }

        lifecycle.transition(surgicalCase, CaseStatus.RESERVED, "KITS_RESERVED", actor,
                String.join(", ", assigned));
        return surgicalCase;
    }

    /**
     * A tray that does not exist still cannot be reserved. What changes once the
     * shortfall is on order is whose problem it is, so the message says so
     * rather than leaving the rep to wonder whether anybody was told.
     */
    private String shortageMessage(SurgicalCase surgicalCase, KitTemplate template, List<CaseKit> trays) {
        String base = "No %s is free for the window around %s (case needs %d of them)"
                .formatted(template.name(), surgicalCase.getSurgeryDate(), countOf(trays, template.id()));

        boolean onOrder = demands.openFor(surgicalCase.getId()).stream()
                .anyMatch(d -> d.getItemId().equals(template.id()));

        return onOrder
                ? base + ". The warehouse has an open order to make one ready"
                : base;
    }

    private long countOf(List<CaseKit> trays, String templateId) {
        return trays.stream().filter(t -> t.getKitTemplateId().equals(templateId)).count();
    }

    // -------------------------------------------------------------- set build

    @Transactional
    public SurgicalCase startSetBuild(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        List<CaseKit> trays = trays(caseId);

        if (buildLines.findByCaseId(caseId).isEmpty()) {
            List<SetBuildLine> lines = new ArrayList<>();
            for (CaseKit tray : trays) {
                KitTemplate template = masterData.requireKitTemplate(tray.getKitTemplateId());
                // The BOM is copied, not referenced: a later change to the
                // mirrored template must not rewrite what the warehouse was
                // asked to pick.
                template.bom().forEach(b -> lines.add(new SetBuildLine(
                        caseId, tray.getId(), b.materialId(), b.materialName(),
                        b.type(), b.critical(), b.quantity())));
            }

            // Materials ordered on their own have no tray and no BOM. They are
            // critical by definition: somebody asked for them by name, unlike an
            // optional line that happens to sit in a tray.
            for (CaseItem item : items(caseId)) {
                if (item.getItemType() != CaseItemType.MATERIAL) {
                    continue;
                }
                MaterialRef material = masterData.material(item.getItemId())
                        .orElseThrow(() -> new IllegalArgumentException("Unknown material: " + item.getItemId()));
                lines.add(new SetBuildLine(caseId, null, material.id(), material.name(),
                        material.type(), true, item.getQuantity()));
            }

            buildLines.saveAll(lines);
        }

        kitStatus(surgicalCase, KitInstanceStatus.IN_BUILD, null);
        lifecycle.transition(surgicalCase, CaseStatus.IN_SET_BUILD, "SET_BUILD_STARTED", actor,
                "%d tray(s), %d line(s) to pick"
                        .formatted(trays.size(), buildLines.findByCaseId(caseId).size()));
        return surgicalCase;
    }

    @Transactional
    public SetBuildLine updateBuildLine(String lineId, int pickedQuantity, String lotNumber, LocalDate expiryDate) {
        SetBuildLine line = buildLines.findById(lineId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown build line: " + lineId));
        line.setPickedQuantity(Math.max(0, pickedQuantity));
        line.setLotNumber(lotNumber);
        line.setExpiryDate(expiryDate);
        return buildLines.save(line);
    }

    /** Convenience for the demo: pick everything, with plausible lots and expiry dates. */
    @Transactional
    public List<SetBuildLine> autoPick(String caseId) {
        List<SetBuildLine> lines = buildLines.findByCaseId(caseId);
        int i = 0;
        for (SetBuildLine line : lines) {
            line.setPickedQuantity(line.getExpectedQuantity());
            if (line.getMaterialType() == MaterialType.IMPLANT) {
                line.setLotNumber("LOT-%s-%03d".formatted(line.getMaterialId().substring(4), ++i));
                line.setExpiryDate(LocalDate.now().plusMonths(9 + (i % 18)));
            }
        }
        return buildLines.saveAll(lines);
    }

    @Transactional
    public SurgicalCase completeSetBuild(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        List<SetBuildLine> lines = buildLines.findByCaseId(caseId);
        Map<String, CaseKit> trays = traysById(caseId);

        List<String> blocking = lines.stream()
                .filter(SetBuildLine::isCritical)
                .filter(l -> l.getPickedQuantity() < l.getExpectedQuantity())
                .map(l -> "%s %s (%d of %d)".formatted(
                        labelOf(trays, l.getCaseKitId()), l.getMaterialName(),
                        l.getPickedQuantity(), l.getExpectedQuantity()))
                .toList();
        if (!blocking.isEmpty()) {
            throw new IllegalStateException("Critical lines are short: " + String.join(", ", blocking));
        }

        List<String> expired = lines.stream()
                .filter(l -> l.getExpiryDate() != null && !l.getExpiryDate().isAfter(surgicalCase.getSurgeryDate()))
                .map(l -> "%s %s (lot %s expires %s)".formatted(
                        labelOf(trays, l.getCaseKitId()), l.getMaterialName(),
                        l.getLotNumber(), l.getExpiryDate()))
                .toList();
        if (!expired.isEmpty()) {
            throw new IllegalStateException(
                    "Implants expire on or before the surgery date: " + String.join(", ", expired));
        }

        lifecycle.transition(surgicalCase, CaseStatus.READY_FOR_DISPATCH, "SET_BUILD_COMPLETED", actor,
                "%d lines picked across %d tray(s)".formatted(lines.size(), trays.size()));
        return surgicalCase;
    }

    // --------------------------------------------------------------- dispatch

    @Transactional
    public SurgicalCase dispatch(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        // Checked before the port call, not after: the ERP would keep the
        // document even though our transaction rolls back.
        lifecycle.requireCanTransition(surgicalCase, CaseStatus.DISPATCHED);

        List<SetBuildLine> lines = buildLines.findByCaseId(caseId);

        GoodsMovementRequest request = new GoodsMovementRequest(
                surgicalCase.getCaseNumber(),
                GoodsMovementRequest.MovementType.GOODS_ISSUE,
                surgicalCase.getHospitalId(),
                lines.stream()
                        .filter(l -> l.getPickedQuantity() > 0)
                        .map(l -> new GoodsMovementRequest.Line(l.getMaterialId(), l.getPickedQuantity(), l.getLotNumber()))
                        .toList());

        GoodsMovementResult result = masterData.postGoodsMovement(request);
        if (!result.success()) {
            // The case stays put. In production this parks on the exception
            // workbench rather than failing the user's click.
            throw new IllegalStateException("Goods issue rejected by the ERP: " + result.message());
        }

        surgicalCase.setGoodsIssueDocument(result.documentNumber());
        kitStatus(surgicalCase, KitInstanceStatus.DISPATCHED, surgicalCase.getHospitalName());
        lifecycle.transition(surgicalCase, CaseStatus.DISPATCHED, "DISPATCHED", actor,
                "%d tray(s) on goods issue document %s"
                        .formatted(trays(caseId).size(), result.documentNumber()));
        return surgicalCase;
    }

    @Transactional
    public SurgicalCase markDelivered(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        kitStatus(surgicalCase, KitInstanceStatus.AT_CUSTOMER, surgicalCase.getHospitalName());
        lifecycle.transition(surgicalCase, CaseStatus.AT_HOSPITAL, "DELIVERED", actor,
                "Received at " + surgicalCase.getHospitalName());
        return surgicalCase;
    }

    // ----------------------------------------------------- return + inspection

    @Transactional
    public SurgicalCase receiveReturn(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        kitStatus(surgicalCase, KitInstanceStatus.IN_TRANSIT_RETURN, "In transit to warehouse");
        lifecycle.transition(surgicalCase, CaseStatus.RETURNED, "RETURN_RECEIVED", actor,
                "%d tray(s) booked in at the warehouse".formatted(trays(caseId).size()));
        return surgicalCase;
    }

    @Transactional
    public SurgicalCase startInspection(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);

        if (inspectionLines.findByCaseId(caseId).isEmpty()) {
            List<InspectionLine> lines = buildLines.findByCaseId(caseId).stream()
                    .filter(b -> b.getPickedQuantity() > 0)
                    .map(b -> new InspectionLine(caseId, b.getCaseKitId(), b.getMaterialId(),
                            b.getMaterialName(), b.getMaterialType(), b.getPickedQuantity()))
                    .toList();
            // Instruments are expected back in full; implants start at zero returned,
            // so until the inspector counts what came back, all of them read as consumed.
            lines.forEach(l -> {
                if (l.getMaterialType() == MaterialType.INSTRUMENT) {
                    l.setReturnedQuantity(l.getDispatchedQuantity());
                }
            });
            inspectionLines.saveAll(lines);
        }

        kitStatus(surgicalCase, KitInstanceStatus.IN_INSPECTION, "Inspection bay");
        lifecycle.transition(surgicalCase, CaseStatus.IN_INSPECTION, "INSPECTION_STARTED", actor,
                "Counting %d tray(s) line by line".formatted(trays(caseId).size()));
        return surgicalCase;
    }

    @Transactional
    public InspectionLine updateInspectionLine(String lineId, int returned, int consumed, int damaged) {
        InspectionLine line = inspectionLines.findById(lineId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown inspection line: " + lineId));
        int r = Math.max(0, returned);
        int d = Math.max(0, damaged);
        // For an implant the consumed count is derived, so whatever the client sent is ignored.
        int c = line.isImplant() ? 0 : Math.max(0, consumed);
        if (r + c + d > line.getDispatchedQuantity()) {
            throw new com.medsetgo.api.error.ApiErrors.BadRequest(
                    "%s: %d returned%s + %d damaged is more than the %d dispatched".formatted(line.getMaterialName(), r,
                            line.isImplant() ? "" : " + %d consumed".formatted(c), d, line.getDispatchedQuantity()));
        }
        line.setReturnedQuantity(r);
        line.setConsumedQuantity(c);
        line.setDamagedQuantity(d);
        line.settle();
        return inspectionLines.save(line);
    }

    @Transactional
    public SurgicalCase completeInspection(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        List<InspectionLine> lines = inspectionLines.findByCaseId(caseId);
        lines.forEach(InspectionLine::settle);
        inspectionLines.saveAll(lines);
        Map<String, CaseKit> trays = traysById(caseId);

        // Consumed implants are billable immediately; they were fitted in theatre.
        // An implant that did not come back is consumed, never "missing".
        List<BillableUsage> usages = new ArrayList<>();
        for (InspectionLine line : lines) {
            if (line.getConsumedQuantity() > 0 && line.getMaterialType() == MaterialType.IMPLANT) {
                usages.add(new BillableUsage(caseId, line.getMaterialId(), line.getMaterialName(),
                        line.getConsumedQuantity(), null,
                        BillableUsage.Kind.IMPLANT_CONSUMED).priced(priceOf(line.getMaterialId())));
            }
        }
        billables.saveAll(usages);

        // Missing instruments and anything returned damaged open the pending-reservation loop.
        // The tray is named so the warehouse knows which one to go and look in.
        List<PendingReservation> raised = new ArrayList<>();
        for (InspectionLine line : lines) {
            String tray = labelOf(trays, line.getCaseKitId());
            if (line.getMissingQuantity() > 0) {
                raised.add(pending(surgicalCase, line, tray, line.getMissingQuantity(),
                        PendingReservation.Reason.MISSING));
            }
            if (line.getDamagedQuantity() > 0) {
                raised.add(pending(surgicalCase, line, tray, line.getDamagedQuantity(),
                        PendingReservation.Reason.DAMAGED));
            }
        }
        pendings.saveAll(raised);

        if (raised.isEmpty()) {
            kitStatus(surgicalCase, KitInstanceStatus.AVAILABLE, "Warehouse");
            lifecycle.transition(surgicalCase, CaseStatus.INSPECTED, "INSPECTION_PASSED", actor,
                    "All %d lines reconciled".formatted(lines.size()));
        } else {
            // Only the trays that are actually short go to quarantine; a clean
            // tray on the same case goes straight back into circulation.
            quarantineTraysWithDiscrepancies(surgicalCase, raised);
            lifecycle.transition(surgicalCase, CaseStatus.PENDING_RESOLUTION, "DISCREPANCIES_RAISED", actor,
                    "%d pending reservation(s) raised with %s"
                            .formatted(raised.size(), surgicalCase.getHospitalName()));
        }
        return surgicalCase;
    }

    private PendingReservation pending(SurgicalCase surgicalCase, InspectionLine line, String tray,
                                       int quantity, PendingReservation.Reason reason) {
        return new PendingReservation(surgicalCase.getId(), surgicalCase.getCaseNumber(),
                surgicalCase.getHospitalId(), surgicalCase.getHospitalName(),
                line.getCaseKitId(), tray,
                line.getMaterialId(), line.getMaterialName(), quantity, reason);
    }

    private void quarantineTraysWithDiscrepancies(SurgicalCase surgicalCase, List<PendingReservation> raised) {
        List<String> short_ = raised.stream().map(PendingReservation::getCaseKitId).distinct().toList();
        for (CaseKit tray : trays(surgicalCase.getId())) {
            if (!tray.isAssigned()) {
                continue;
            }
            boolean clean = !short_.contains(tray.getId());
            setKitStatus(tray, clean ? KitInstanceStatus.AVAILABLE : KitInstanceStatus.QUARANTINE,
                    clean ? "Warehouse" : "Quarantine");
        }
    }

    // ----------------------------------------------------- pending reservation

    @Transactional
    public PendingReservation respondToPending(String pendingId, PendingReservation.HospitalResponse response,
                                               String note, String actor) {
        PendingReservation pending = pendings.findById(pendingId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown pending reservation: " + pendingId));
        SurgicalCase surgicalCase = require(pending.getCaseId());

        pending.setHospitalResponse(response);
        pending.setResolutionNote(note);

        if (response == PendingReservation.HospitalResponse.WILL_RETURN) {
            pending.setStatus(PendingReservation.Status.AWAITING_RETURN);
        } else {
            pending.setStatus(PendingReservation.Status.RESOLVED);
            pending.setResolvedAt(Instant.now());

            if (pending.isBillable()) {
                BillableUsage.Kind kind = switch (response) {
                    case LOST -> BillableUsage.Kind.MISSING_CHARGE;
                    case DAMAGED_IN_THEATRE -> BillableUsage.Kind.DAMAGE_CHARGE;
                    default -> BillableUsage.Kind.IMPLANT_CONSUMED;
                };
                billables.save(new BillableUsage(pending.getCaseId(), pending.getMaterialId(),
                        "%s (%s)".formatted(pending.getMaterialName(), response.name().toLowerCase().replace('_', ' ')),
                        pending.getQuantity(), null, kind).priced(priceOf(pending.getMaterialId())));
            }
        }
        pendings.save(pending);

        lifecycle.record(surgicalCase, "PENDING_RESPONSE", surgicalCase.getStatus(), surgicalCase.getStatus(), actor,
                "%s %s x%d -> %s".formatted(pending.getCaseKitLabel(), pending.getMaterialName(),
                        pending.getQuantity(), response));

        releaseTrayIfSettled(pending.getCaseKitId());
        closePendingLoopIfSettled(surgicalCase, actor);
        return pending;
    }

    /** A tray comes out of quarantine as soon as its own discrepancies settle. */
    private void releaseTrayIfSettled(String caseKitId) {
        if (caseKitId == null) {
            return;
        }
        boolean settled = pendings.findByCaseKitId(caseKitId).stream()
                .allMatch(p -> p.getStatus() == PendingReservation.Status.RESOLVED);
        if (!settled) {
            return;
        }
        caseKits.findById(caseKitId)
                .filter(CaseKit::isAssigned)
                .ifPresent(tray -> setKitStatus(tray, KitInstanceStatus.AVAILABLE, "Warehouse"));
    }

    private void closePendingLoopIfSettled(SurgicalCase surgicalCase, String actor) {
        if (surgicalCase.getStatus() != CaseStatus.PENDING_RESOLUTION) {
            return;
        }
        boolean allSettled = pendings.findByCaseId(surgicalCase.getId()).stream()
                .allMatch(p -> p.getStatus() == PendingReservation.Status.RESOLVED);
        if (allSettled) {
            lifecycle.transition(surgicalCase, CaseStatus.INSPECTED, "DISCREPANCIES_SETTLED", actor,
                    "All pending reservations resolved");
        }
    }

    // --------------------------------------------------------------- invoicing

    @Transactional
    public SurgicalCase invoice(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        lifecycle.requireCanTransition(surgicalCase, CaseStatus.INVOICED);

        List<BillableUsage> usages = billables.findByCaseId(caseId);

        BillingRequest request = new BillingRequest(
                surgicalCase.getCaseNumber(),
                surgicalCase.getHospitalId(),
                currency.baseCurrency(com.medsetgo.tenant.TenantContext.current()),
                usages.stream()
                        .map(u -> new BillingRequest.Line(u.getMaterialId(), u.getDescription(),
                                u.getQuantity(), u.getUnitPrice()))
                        .toList());

        BillingResult result = masterData.createBillingDocument(request);
        if (!result.success()) {
            throw new IllegalStateException("Billing rejected: " + result.message());
        }

        surgicalCase.setBillingDocument(result.documentNumber());
        lifecycle.transition(surgicalCase, CaseStatus.INVOICED, "INVOICED", actor,
                "Billing document %s for %s %s".formatted(
                        result.documentNumber(), result.currency(), result.totalAmount()));
        return surgicalCase;
    }

    @Transactional
    public SurgicalCase close(String caseId, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        releaseReservations(caseId);
        kitStatus(surgicalCase, KitInstanceStatus.AVAILABLE, "Warehouse");
        lifecycle.transition(surgicalCase, CaseStatus.CLOSED, "CASE_CLOSED", actor,
                "%d tray(s) back in circulation".formatted(trays(caseId).size()));
        return surgicalCase;
    }

    @Transactional
    public SurgicalCase cancel(String caseId, String reason, String actor) {
        SurgicalCase surgicalCase = require(caseId);
        releaseReservations(caseId);
        kitStatus(surgicalCase, KitInstanceStatus.AVAILABLE, "Warehouse");
        lifecycle.transition(surgicalCase, CaseStatus.CANCELLED, "CASE_CANCELLED", actor, reason);
        return surgicalCase;
    }

    private void releaseReservations(String caseId) {
        reservations.findByCaseId(caseId).forEach(r -> {
            r.setStatus(Reservation.Status.RELEASED);
            reservations.save(r);
        });
    }

    // ----------------------------------------------------------------- helpers

    public SurgicalCase require(String caseId) {
        return cases.findById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown case: " + caseId));
    }

    public List<CaseItem> items(String caseId) {
        return caseItems.findByCaseIdOrderByItemTypeAscItemNameAsc(caseId);
    }

    public List<CaseKit> trays(String caseId) {
        return caseKits.findByCaseIdOrderByKitTemplateIdAscSequenceAsc(caseId);
    }

    private Map<String, CaseKit> traysById(String caseId) {
        Map<String, CaseKit> byId = new LinkedHashMap<>();
        trays(caseId).forEach(t -> byId.put(t.getId(), t));
        return byId;
    }

    /** Loose lines have no tray, so they get a label of their own. */
    private String labelOf(Map<String, CaseKit> trays, String caseKitId) {
        if (caseKitId == null) {
            return "Loose";
        }
        CaseKit tray = trays.get(caseKitId);
        return tray == null ? "Loose" : tray.label();
    }

    /** Applies a physical state to every tray assigned to the case. */
    private void kitStatus(SurgicalCase surgicalCase, KitInstanceStatus status, String location) {
        trays(surgicalCase.getId()).stream()
                .filter(CaseKit::isAssigned)
                .forEach(tray -> setKitStatus(tray, status, location));
    }

    private void setKitStatus(CaseKit tray, KitInstanceStatus status, String location) {
        Optional<KitInstance> instance = kits.findById(tray.getKitInstanceId());
        instance.ifPresent(k -> {
            k.setStatus(status);
            if (location != null) {
                k.setCurrentLocation(location);
            }
            kits.save(k);
        });
    }

    /**
     * The one place a price is decided: the catalogue price, converted to the
     * customer's base currency. No rate configured fails loudly instead of
     * billing euros as rupees.
     */
    private com.medsetgo.currency.CurrencyService.Converted priceOf(String materialId) {
        java.util.Optional<MaterialRef> material = masterData.material(materialId);
        return currency.toBase(com.medsetgo.tenant.TenantContext.current(),
                material.map(MaterialRef::listPrice).orElse(BigDecimal.ZERO),
                material.map(MaterialRef::currency).orElse(null));
    }
}
