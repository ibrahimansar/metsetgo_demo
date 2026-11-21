package com.medsetgo.domain.service;

import com.medsetgo.domain.model.CaseEvent;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.CaseEventRepository;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The transition table is data, not scattered if-statements, because customers
 * differ: some skip set build for pre-assembled trays, some require a second
 * inspection signature. Making the graph configurable per tenant later is then
 * a change of where this map comes from, not a rewrite.
 */
@Service
public class LifecycleEngine {

    private static final Map<CaseStatus, Set<CaseStatus>> TRANSITIONS = new EnumMap<>(CaseStatus.class);

    static {
        TRANSITIONS.put(CaseStatus.BOOKED, Set.of(CaseStatus.RESERVED, CaseStatus.CANCELLED));
        TRANSITIONS.put(CaseStatus.RESERVED, Set.of(CaseStatus.IN_SET_BUILD, CaseStatus.CANCELLED));
        TRANSITIONS.put(CaseStatus.IN_SET_BUILD, Set.of(CaseStatus.READY_FOR_DISPATCH, CaseStatus.CANCELLED));
        TRANSITIONS.put(CaseStatus.READY_FOR_DISPATCH, Set.of(CaseStatus.DISPATCHED, CaseStatus.CANCELLED));
        TRANSITIONS.put(CaseStatus.DISPATCHED, Set.of(CaseStatus.AT_HOSPITAL));
        TRANSITIONS.put(CaseStatus.AT_HOSPITAL, Set.of(CaseStatus.RETURNED));
        TRANSITIONS.put(CaseStatus.RETURNED, Set.of(CaseStatus.IN_INSPECTION));
        TRANSITIONS.put(CaseStatus.IN_INSPECTION, Set.of(CaseStatus.INSPECTED, CaseStatus.PENDING_RESOLUTION));
        TRANSITIONS.put(CaseStatus.PENDING_RESOLUTION, Set.of(CaseStatus.INSPECTED));
        TRANSITIONS.put(CaseStatus.INSPECTED, Set.of(CaseStatus.INVOICED));
        TRANSITIONS.put(CaseStatus.INVOICED, Set.of(CaseStatus.CLOSED));
        TRANSITIONS.put(CaseStatus.CLOSED, Set.of());
        TRANSITIONS.put(CaseStatus.CANCELLED, Set.of());
    }

    private final CaseEventRepository events;
    private final org.springframework.context.ApplicationEventPublisher publisher;

    public LifecycleEngine(CaseEventRepository events, org.springframework.context.ApplicationEventPublisher publisher) {
        this.events = events;
        this.publisher = publisher;
    }

    public Set<CaseStatus> allowedFrom(CaseStatus status) {
        return TRANSITIONS.getOrDefault(status, Set.of());
    }

    public boolean canTransition(CaseStatus from, CaseStatus to) {
        return allowedFrom(from).contains(to);
    }

    /**
     * Checks a move is legal without making it. Call this before anything that
     * reaches a remote system: a rolled-back transaction does not un-post a
     * goods issue that an ERP has already accepted.
     */
    public void requireCanTransition(SurgicalCase surgicalCase, CaseStatus to) {
        CaseStatus from = surgicalCase.getStatus();
        if (from != to && !canTransition(from, to)) {
            throw new IllegalStateException(
                    "Illegal transition %s -> %s for case %s. Allowed: %s"
                            .formatted(from, to, surgicalCase.getCaseNumber(), allowedFrom(from)));
        }
    }

    /**
     * Applies a transition and writes the audit event in the same transaction as
     * the caller. Rejecting an illegal move here is what keeps every other
     * service from having to re-check the lifecycle.
     */
    public void transition(SurgicalCase surgicalCase, CaseStatus to, String eventType, String actor, String detail) {
        CaseStatus from = surgicalCase.getStatus();
        if (from == to) {
            record(surgicalCase, eventType, from, to, actor, detail);
            return;
        }
        requireCanTransition(surgicalCase, to);
        surgicalCase.setStatus(to);
        surgicalCase.touch();
        record(surgicalCase, eventType, from, to, actor, detail);
    }

    /** Side-loop events (pending reservations, notes) that do not move the case. */
    public void record(SurgicalCase surgicalCase, String type, CaseStatus from, CaseStatus to,
                       String actor, String detail) {
        events.save(new CaseEvent(surgicalCase.getId(), type, from, to, actor, detail));
        publish(surgicalCase.getId(), type, from, to, actor, detail);
    }

    /**
     * Same, for a loop worked away from the case screen — the warehouse queue —
     * where only the case id is to hand and nothing about the case itself moves.
     */
    public void recordForCase(String caseId, String type, String actor, String detail) {
        events.save(new CaseEvent(caseId, type, null, null, actor, detail));
        publish(caseId, type, null, null, actor, detail);
    }

    /** Every audit event is also news for someone; the notification module decides for whom, after commit. */
    private void publish(String caseId, String type, CaseStatus from, CaseStatus to, String actor, String detail) {
        publisher.publishEvent(new com.medsetgo.domain.event.CaseActivity(
                com.medsetgo.tenant.TenantContext.current(), caseId, type, from, to, actor, detail));
    }

    public List<CaseEvent> timeline(String caseId) {
        return events.findByCaseIdOrderByOccurredAtAsc(caseId);
    }
}
