package com.medsetgo.domain.service;

import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.InspectionLine;
import com.medsetgo.domain.model.PendingReservation;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.InspectionLineRepository;
import com.medsetgo.domain.repo.PendingReservationRepository;
import com.medsetgo.domain.repo.SurgicalCaseRepository;
import com.medsetgo.integration.model.MaterialType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Test-only controls for moving a case around the lifecycle quickly.
 *
 * This exists so the screens can be exercised without clicking through a whole
 * surgery every time. It is deliberately a separate service behind a property
 * rather than extra methods on {@link CaseService}: the lifecycle rules are the
 * product, and nothing in the real flow should be able to reach past them by
 * accident.
 */
@Service
@ConditionalOnProperty(name = "medsetgo.demo.allow-status-override", havingValue = "true")
public class DemoControlService {

    /** Stops a mis-specified target spinning the replay loop forever. */
    private static final int MAX_STEPS = 24;

    private final CaseService cases;
    private final SurgicalCaseRepository caseRepository;
    private final InspectionLineRepository inspectionLines;
    private final PendingReservationRepository pendings;
    private final LifecycleEngine lifecycle;

    public DemoControlService(CaseService cases, SurgicalCaseRepository caseRepository,
                              InspectionLineRepository inspectionLines,
                              PendingReservationRepository pendings, LifecycleEngine lifecycle) {
        this.cases = cases;
        this.caseRepository = caseRepository;
        this.inspectionLines = inspectionLines;
        this.pendings = pendings;
        this.lifecycle = lifecycle;
    }

    /**
     * Replays the real transitions until the case reaches {@code target}.
     *
     * Preferred over forcing, because the case ends up with trays reserved, a
     * picked set build and a genuine timeline rather than a status label with
     * nothing behind it.
     */
    @Transactional
    public SurgicalCase advanceTo(String caseId, CaseStatus target, String actor) {
        SurgicalCase surgicalCase = cases.require(caseId);
        if (surgicalCase.getStatus() == target) {
            return surgicalCase;
        }

        for (int step = 0; step < MAX_STEPS; step++) {
            CaseStatus before = surgicalCase.getStatus();
            advanceOneStep(surgicalCase, target, actor);

            surgicalCase = cases.require(caseId);
            if (surgicalCase.getStatus() == target) {
                return surgicalCase;
            }
            if (surgicalCase.getStatus() == before) {
                break;
            }
        }

        throw new IllegalStateException(
                "Cannot reach %s from %s by replaying the lifecycle; force it instead"
                        .formatted(target, surgicalCase.getStatus()));
    }

    private void advanceOneStep(SurgicalCase surgicalCase, CaseStatus target, String actor) {
        String id = surgicalCase.getId();
        switch (surgicalCase.getStatus()) {
            // After a backwards override the trays may still be held, and the
            // real reserve rightly refuses to reserve them twice.
            case BOOKED -> {
                if (cases.trays(id).stream().anyMatch(t -> !t.isAssigned())) {
                    cases.reserve(id, actor);
                } else {
                    forceStatus(id, CaseStatus.RESERVED, actor);
                }
            }
            case RESERVED -> cases.startSetBuild(id, actor);
            case IN_SET_BUILD -> {
                cases.autoPick(id);
                cases.completeSetBuild(id, actor);
            }
            case READY_FOR_DISPATCH -> cases.dispatch(id, actor);
            case DISPATCHED -> cases.markDelivered(id, actor);
            case AT_HOSPITAL -> cases.receiveReturn(id, actor);
            case RETURNED -> cases.startInspection(id, actor);
            case IN_INSPECTION -> {
                // Reaching PENDING_RESOLUTION needs something not to reconcile,
                // so the counts we invent depend on where we are headed.
                autoCount(id, target == CaseStatus.PENDING_RESOLUTION);
                cases.completeInspection(id, actor);
            }
            case PENDING_RESOLUTION -> {
                List<PendingReservation> open = pendings.findByCaseId(id).stream()
                        .filter(p -> p.getStatus() != PendingReservation.Status.RESOLVED)
                        .toList();
                if (open.isEmpty()) {
                    // Nothing to settle, which only happens after an override.
                    forceStatus(id, CaseStatus.INSPECTED, actor);
                } else {
                    open.forEach(p -> cases.respondToPending(p.getId(),
                            PendingReservation.HospitalResponse.FOUND_AND_RETURNED,
                            "Returned on the next collection", actor));
                }
            }
            case INSPECTED -> cases.invoice(id, actor);
            case INVOICED -> cases.close(id, actor);
            default -> {
                // CLOSED and CANCELLED go nowhere; the caller's loop stops.
            }
        }
    }

    /**
     * Fills in plausible inspection counts: a couple of implants fitted, the
     * rest back on the shelf, so the case has billable usage behind it.
     */
    private void autoCount(String caseId, boolean leaveDiscrepancy) {
        List<InspectionLine> lines = inspectionLines.findByCaseId(caseId);
        boolean shorted = false;

        for (InspectionLine line : lines) {
            int dispatched = line.getDispatchedQuantity();
            int consumed = line.getMaterialType() == MaterialType.IMPLANT ? Math.min(2, dispatched) : 0;
            int returned = dispatched - consumed;

            if (leaveDiscrepancy && !shorted && returned > 0) {
                returned -= 1;
                shorted = true;
            }
            cases.updateInspectionLine(line.getId(), returned, consumed, 0);
        }
    }

    /**
     * Sets the status outright, including backwards. Nothing is replayed, so the
     * case may well be inconsistent afterwards; the timeline says so explicitly
     * rather than letting an override pass for a real transition.
     */
    @Transactional
    public SurgicalCase forceStatus(String caseId, CaseStatus target, String actor) {
        SurgicalCase surgicalCase = cases.require(caseId);
        CaseStatus from = surgicalCase.getStatus();

        if (from == target) {
            return surgicalCase;
        }

        surgicalCase.setStatus(target);
        surgicalCase.touch();
        caseRepository.save(surgicalCase);

        lifecycle.record(surgicalCase, "STATUS_OVERRIDDEN", from, target, actor,
                "Test override: %s -> %s without running the lifecycle".formatted(from, target));
        return surgicalCase;
    }
}
