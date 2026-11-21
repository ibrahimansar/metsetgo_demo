package com.medsetgo.integration.model;

import java.util.List;

/**
 * The definition of a surgical set, e.g. "SP_1 - Spine Posterior Fixation Set".
 * Mirrored data: the customer maintains this in their PIM / SAP MM.
 */
public record KitTemplate(
        String id,
        String name,
        String specialty,
        String description,
        int turnaroundDays,
        List<KitBomLine> bom
) {
}
