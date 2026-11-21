package com.medsetgo.domain.service;

import com.medsetgo.domain.model.CaseItem;
import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.model.DemandRequest;
import com.medsetgo.domain.model.DemandStatus;
import com.medsetgo.domain.model.KitInstance;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.DemandRequestRepository;
import com.medsetgo.domain.event.CaseSupplyReady;
import com.medsetgo.domain.repo.KitInstanceRepository;
import com.medsetgo.integration.model.GoodsMovementRequest;
import com.medsetgo.integration.model.GoodsMovementResult;
import com.medsetgo.integration.model.KitTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Orders short items from the warehouse, and tracks whether they turned up.
 *
 * The rule the business runs on: a surgery date is set by the hospital, so a
 * booking is never blocked for want of stock. Whatever is short at booking
 * becomes a job on the warehouse — "make this ready" — and the case carries the
 * open jobs with it until they are answered one way or the other.
 */
@Service
public class DemandService {

    /** The warehouse this demo supplies from. A real deployment resolves it per case. */
    private static final String SUPPLYING_WAREHOUSE = "WH-SOUTH";

    private static final List<DemandStatus> OPEN_STATUSES =
            List.of(DemandStatus.REQUESTED, DemandStatus.ACKNOWLEDGED);

    private final DemandRequestRepository demands;
    private final KitInstanceRepository kits;
    private final AvailabilityService availability;
    private final MasterDataService masterData;
    private final LifecycleEngine lifecycle;
    private final ApplicationEventPublisher events;

    public DemandService(DemandRequestRepository demands, KitInstanceRepository kits,
                         AvailabilityService availability, MasterDataService masterData,
                         LifecycleEngine lifecycle, ApplicationEventPublisher events) {
        this.demands = demands;
        this.kits = kits;
        this.availability = availability;
        this.masterData = masterData;
        this.lifecycle = lifecycle;
        this.events = events;
    }

    // ------------------------------------------------------------- raising

    /**
     * Raises one order per short line at booking time.
     *
     * Called inside the booking transaction so a case can never exist with its
     * shortfalls unrecorded: that is the whole promise made to the rep when the
     * booking screen let them through with a red line.
     */
    @Transactional
    public List<DemandRequest> raiseFor(SurgicalCase surgicalCase, List<CaseItem> items, String actor) {
        List<DemandRequest> raised = new ArrayList<>();

        for (CaseItem item : items) {
            int shortBy = availability.shortfall(item.getItemType(), item.getItemId(),
                    item.getQuantity(), surgicalCase.getSurgeryDate());
            if (shortBy == 0) {
                continue;
            }

            DemandRequest demand = new DemandRequest(
                    surgicalCase.getId(), surgicalCase.getCaseNumber(), surgicalCase.getHospitalName(),
                    surgicalCase.getSurgeryDate(), item.getItemType(), item.getItemId(), item.getItemName(),
                    item.getQuantity(), shortBy);
            demands.save(demand);
            raised.add(demand);

            lifecycle.record(surgicalCase, "DEMAND_RAISED", null, null, actor,
                    "Warehouse to make ready %d x %s (short of %d ordered) by %s"
                            .formatted(shortBy, item.getItemName(), item.getQuantity(),
                                    surgicalCase.getSurgeryDate()));
        }

        return raised;
    }

    // ------------------------------------------------------------- reading

    public List<DemandRequest> forCase(String caseId) {
        return demands.findByCaseIdOrderByRaisedAtAsc(caseId);
    }

    public List<DemandRequest> openFor(String caseId) {
        return demands.findByCaseIdAndStatusIn(caseId, OPEN_STATUSES);
    }

    /** The warehouse queue, soonest surgery first; nothing else orders the work sensibly. */
    public List<DemandRequest> queue(boolean openOnly) {
        return openOnly
                ? demands.findByStatusInOrderBySurgeryDateAsc(OPEN_STATUSES)
                : demands.findAllByOrderBySurgeryDateAsc();
    }

    public long openCount() {
        return demands.findByStatusInOrderBySurgeryDateAsc(OPEN_STATUSES).size();
    }

    // ------------------------------------------------- warehouse responses

    @Transactional
    public DemandRequest acknowledge(String demandId, String actor) {
        DemandRequest demand = require(demandId);
        if (demand.getStatus() != DemandStatus.REQUESTED) {
            throw new IllegalStateException(
                    "Demand is already %s".formatted(demand.getStatus()));
        }
        demand.setStatus(DemandStatus.ACKNOWLEDGED);
        record(demand, "DEMAND_ACKNOWLEDGED", actor,
                "%s accepted %d x %s".formatted(actor, demand.getShortQuantity(), demand.getItemName()));
        return demands.save(demand);
    }

    /**
     * The warehouse says the item exists now.
     *
     * For a kit that means new trays, which are ours to create — the case can be
     * reserved the moment this lands. For a material it means stock the customer's
     * own system owns, so all we can do is post the receipt through the port and
     * let the next mirror sync show it.
     */
    @Transactional
    public DemandRequest markReady(String demandId, String note, String actor) {
        DemandRequest demand = require(demandId);
        requireOpen(demand);

        String reference = demand.getItemType() == CaseItemType.KIT
                ? buildTrays(demand)
                : receiveStock(demand);

        demand.setStatus(DemandStatus.READY);
        demand.setNote(note);
        demand.setFulfilmentReference(reference);
        demand.setSettledAt(Instant.now());

        record(demand, "DEMAND_READY", actor,
                "%d x %s made ready (%s)".formatted(demand.getShortQuantity(), demand.getItemName(), reference));
        demands.save(demand);

        // Announced only once nothing is outstanding. Reserving a case that is
        // still short of its second tray would fail anyway, since reservation is
        // all or nothing.
        if (fullySupplied(demand.getCaseId())) {
            events.publishEvent(new CaseSupplyReady(demand.getCaseId()));
        }

        return demand;
    }

    /**
     * Every order on the case answered, and answered with a yes.
     *
     * A refusal counts as settled for the queue but not for this: there is still
     * something the case needs that nobody is going to supply, and quietly
     * reserving the rest would hide that.
     */
    private boolean fullySupplied(String caseId) {
        return forCase(caseId).stream().allMatch(d -> d.getStatus() == DemandStatus.READY);
    }

    /**
     * The one honest escape hatch. Forcing the warehouse is the default, but a
     * tray that does not exist cannot be conjured, and a case nobody can serve
     * must say so loudly rather than fail silently at reservation.
     */
    @Transactional
    public DemandRequest reject(String demandId, String reason, String actor) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalStateException("Refusing a demand needs a reason");
        }
        DemandRequest demand = require(demandId);
        requireOpen(demand);

        demand.setStatus(DemandStatus.REJECTED);
        demand.setNote(reason);
        demand.setSettledAt(Instant.now());

        record(demand, "DEMAND_REJECTED", actor,
                "Cannot supply %d x %s: %s".formatted(demand.getShortQuantity(), demand.getItemName(), reason));
        return demands.save(demand);
    }

    // ------------------------------------------------------------ internals

    /** New physical trays, built to the template and parked in the warehouse. */
    private String buildTrays(DemandRequest demand) {
        KitTemplate template = masterData.requireKitTemplate(demand.getItemId());

        List<String> serials = new ArrayList<>();
        for (int i = 0; i < demand.getShortQuantity(); i++) {
            KitInstance instance = new KitInstance(nextSerial(template.id()), template.id(),
                    template.name(), SUPPLYING_WAREHOUSE, template.turnaroundDays());
            kits.save(instance);
            serials.add(instance.getSerialNumber());
        }
        return String.join(", ", serials);
    }

    /**
     * Serials are sequential per template, so the next one is one past the
     * highest in use rather than one past the count: trays are never deleted,
     * but counting would collide the moment one was.
     */
    private String nextSerial(String templateId) {
        int highest = kits.findByKitTemplateId(templateId).stream()
                .map(KitInstance::getSerialNumber)
                .filter(serial -> serial.startsWith(templateId + "-"))
                .map(serial -> serial.substring(templateId.length() + 1))
                .filter(suffix -> suffix.chars().allMatch(Character::isDigit))
                .mapToInt(Integer::parseInt)
                .max()
                .orElse(0);
        return "%s-%03d".formatted(templateId, highest + 1);
    }

    /** Stock belongs to the customer's system, so this is a delegated write, not ours. */
    private String receiveStock(DemandRequest demand) {
        GoodsMovementResult result = masterData.postGoodsMovement(new GoodsMovementRequest(
                demand.getCaseNumber(),
                GoodsMovementRequest.MovementType.GOODS_RECEIPT,
                // No counterparty: this comes in from the manufacturer, not from a hospital.
                null,
                List.of(new GoodsMovementRequest.Line(demand.getItemId(), demand.getShortQuantity(), null))));

        if (!result.success()) {
            throw new IllegalStateException("Goods receipt rejected: " + result.message());
        }
        return "Goods receipt " + result.documentNumber();
    }

    private void requireOpen(DemandRequest demand) {
        if (demand.getStatus().isSettled()) {
            throw new IllegalStateException(
                    "Demand for %s was already %s".formatted(demand.getItemName(), demand.getStatus()));
        }
    }

    /** Demands are worked outside the case screen, so the case timeline has to hear about it. */
    private void record(DemandRequest demand, String type, String actor, String detail) {
        lifecycle.recordForCase(demand.getCaseId(), type, actor, detail);
    }

    private DemandRequest require(String demandId) {
        return demands.findById(demandId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown demand: " + demandId));
    }
}
