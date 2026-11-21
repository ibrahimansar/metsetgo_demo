package com.medsetgo.domain.service;

import com.medsetgo.domain.event.CaseSupplyReady;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.SurgicalCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Reserves a case the moment the warehouse has made everything it was short of
 * ready. Nobody has to come back to the case and press the button: the whole
 * point of forcing the warehouse was to get the trays held for that date.
 */
@Component
public class AutoReserveOnSupplyReady {

    private static final Logger log = LoggerFactory.getLogger(AutoReserveOnSupplyReady.class);

    /** Shows up in the case timeline, so it reads as the system and not as a person. */
    private static final String ACTOR = "auto-reserve";

    private final CaseService cases;

    public AutoReserveOnSupplyReady(CaseService cases) {
        this.cases = cases;
    }

    /**
     * After commit, deliberately: the demand is fulfilled either way, and a
     * reservation that then fails must not roll back the warehouse's work.
     *
     * REQUIRES_NEW is not optional here. After commit the original transaction
     * is still bound to the thread, so a plain @Transactional would join a
     * transaction that has already committed and quietly write nothing.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onSupplyReady(CaseSupplyReady event) {
        SurgicalCase surgicalCase = cases.require(event.caseId());

        // Anything past BOOKED was reserved by hand, or the case was cancelled
        // while the warehouse was working. Either way it is not ours to move.
        if (surgicalCase.getStatus() != CaseStatus.BOOKED) {
            return;
        }

        try {
            cases.reserve(event.caseId(), ACTOR);
        } catch (RuntimeException e) {
            // Another case can take the last free tray between the warehouse
            // finishing and this running. The case stays BOOKED and whoever
            // opens it gets the real reason when they reserve it themselves.
            log.warn("Could not auto-reserve {} after supply was made ready: {}",
                    surgicalCase.getCaseNumber(), e.getMessage());
        }
    }
}
