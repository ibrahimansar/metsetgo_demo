package com.medsetgo.domain.event;

import com.medsetgo.domain.model.CaseStatus;

/** Something happened to a case: raised for every timeline entry, consumed after commit. */
public record CaseActivity(String tenantId, String caseId, String type, CaseStatus from, CaseStatus to,
                           String actor, String detail) {
}
