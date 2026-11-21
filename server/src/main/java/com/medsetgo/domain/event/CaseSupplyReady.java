package com.medsetgo.domain.event;

/**
 * Every on-demand order on a case has been made ready, and none was refused.
 *
 * An event rather than a direct call because the warehouse screen must not have
 * to know what happens next: booking already depends on demands, so demands
 * calling back into booking would close the circle.
 */
public record CaseSupplyReady(String caseId) {
}
