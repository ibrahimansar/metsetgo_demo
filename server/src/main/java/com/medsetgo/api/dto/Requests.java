package com.medsetgo.api.dto;

import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.PendingReservation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

public final class Requests {

    private Requests() {
    }

    public record BookCase(
            @NotBlank String hospitalId,
            @NotBlank String surgeonId,
            @NotBlank String repId,
            @NotEmpty @Valid List<ItemLine> items,
            @NotNull LocalDate surgeryDate,
            String notes,
            String actor
    ) {
    }

    /** One ordered line: a kit or a loose material, and how many. */
    public record ItemLine(
            @NotNull CaseItemType itemType,
            @NotBlank String itemId,
            @Min(1) int quantity
    ) {
    }

    public record Reserve(String actor) {
    }

    public record Actor(String actor) {
    }

    public record Cancel(String reason, String actor) {
    }

    /** Demo only: where to move a case for testing. */
    public record SetStatus(@NotNull CaseStatus status, String actor) {
    }

    public record UpdateBuildLine(int pickedQuantity, String lotNumber, LocalDate expiryDate) {
    }

    public record UpdateInspectionLine(int returnedQuantity, int consumedQuantity, int damagedQuantity) {
    }

    /** What the warehouse says when it has made a short item ready. */
    public record FulfilDemand(String note, String actor) {
    }

    /** Refusing a demand is allowed, but never silently: a reason is the whole point. */
    public record RejectDemand(@NotBlank String reason, String actor) {
    }

    public record RespondToPending(
            @NotNull PendingReservation.HospitalResponse response,
            String note,
            String actor
    ) {
    }
}
