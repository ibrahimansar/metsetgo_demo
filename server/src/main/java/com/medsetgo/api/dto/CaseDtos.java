package com.medsetgo.api.dto;

import com.medsetgo.domain.model.BillableUsage;
import com.medsetgo.domain.model.CaseEvent;
import com.medsetgo.domain.model.CaseItem;
import com.medsetgo.domain.model.CaseKit;
import com.medsetgo.domain.model.DemandRequest;
import com.medsetgo.domain.model.InspectionLine;
import com.medsetgo.domain.model.PendingReservation;
import com.medsetgo.domain.model.SetBuildLine;
import com.medsetgo.domain.model.SurgicalCase;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CaseDtos {

    private CaseDtos() {
    }

    /** One physical tray on a case. */
    public record CaseKitDto(String id, String kitTemplateId, String kitTemplateName,
                             int sequence, String label, String kitInstanceSerial) {
        public static CaseKitDto of(CaseKit k) {
            return new CaseKitDto(k.getId(), k.getKitTemplateId(), k.getKitTemplateName(),
                    k.getSequence(), k.label(), k.getKitInstanceSerial());
        }
    }

    /**
     * What was ordered, as the person booking would read it back: names and
     * counts, no internal ids.
     */
    public record ItemDto(String itemType, String itemName, int quantity, String itemKind) {
        public static ItemDto of(CaseItem i) {
            return new ItemDto(i.getItemType().name(), i.getItemName(), i.getQuantity(), i.getItemKind());
        }
    }

    public record CaseSummary(
            String id,
            String caseNumber,
            String hospitalName,
            String surgeonName,
            String repName,
            List<ItemDto> items,
            int trayCount,
            LocalDate surgeryDate,
            String status,
            String statusDescription,
            Instant updatedAt,
            String repId,
            String bookedBy,
            int reservedTrays,
            int openDemands,
            String bookingId,
            String bookingNumber,
            String patientName,
            LocalDate deliveryDate,
            String stage,
            String stageLabel
    ) {
        public static CaseSummary of(SurgicalCase c, List<CaseItem> items, List<CaseKit> trays) {
            return of(c, items, trays, 0);
        }

        public static CaseSummary of(SurgicalCase c, List<CaseItem> items, List<CaseKit> trays, int openDemands) {
            return new CaseSummary(c.getId(), c.getCaseNumber(), c.getHospitalName(), c.getSurgeonName(),
                    c.getRepName(), items.stream().map(ItemDto::of).toList(), trays.size(),
                    c.getSurgeryDate(),
                    c.getStatus().name(), c.getStatus().getDescription(), c.getUpdatedAt(),
                    c.getRepId(), c.getBookedBy(),
                    (int) trays.stream().filter(t -> t.getKitInstanceId() != null).count(), openDemands,
                    c.getBookingId(), c.getBookingNumber(), c.getPatientName(), c.getDeliveryDate(),
                    com.medsetgo.booking.ReservationStage.of(c.getStatus()).name(),
                    com.medsetgo.booking.ReservationStage.of(c.getStatus()).getLabel());
        }
    }

    public record BuildLineDto(String id, String caseKitId, String materialId, String materialName,
                               String materialType, boolean critical, int expectedQuantity,
                               int pickedQuantity, String lotNumber, LocalDate expiryDate) {
        public static BuildLineDto of(SetBuildLine l) {
            return new BuildLineDto(l.getId(), l.getCaseKitId(), l.getMaterialId(), l.getMaterialName(),
                    l.getMaterialType().name(), l.isCritical(), l.getExpectedQuantity(),
                    l.getPickedQuantity(), l.getLotNumber(), l.getExpiryDate());
        }
    }

    public record InspectionLineDto(String id, String caseKitId, String materialId, String materialName,
                                    String materialType, int dispatchedQuantity, int returnedQuantity,
                                    int consumedQuantity, int damagedQuantity, int missingQuantity,
                                    boolean reconciled) {
        public static InspectionLineDto of(InspectionLine l) {
            return new InspectionLineDto(l.getId(), l.getCaseKitId(), l.getMaterialId(), l.getMaterialName(),
                    l.getMaterialType().name(), l.getDispatchedQuantity(), l.getReturnedQuantity(),
                    l.getConsumedQuantity(), l.getDamagedQuantity(), l.getMissingQuantity(), l.isReconciled());
        }
    }

    public record PendingDto(String id, String caseId, String caseNumber, String hospitalName,
                             String caseKitId, String caseKitLabel,
                             String materialId, String materialName, int quantity, String reason,
                             String status, String hospitalResponse, String resolutionNote,
                             Instant raisedAt, Instant resolvedAt) {
        public static PendingDto of(PendingReservation p) {
            return new PendingDto(p.getId(), p.getCaseId(), p.getCaseNumber(), p.getHospitalName(),
                    p.getCaseKitId(), p.getCaseKitLabel(),
                    p.getMaterialId(), p.getMaterialName(), p.getQuantity(), p.getReason().name(),
                    p.getStatus().name(),
                    p.getHospitalResponse() == null ? null : p.getHospitalResponse().name(),
                    p.getResolutionNote(), p.getRaisedAt(), p.getResolvedAt());
        }
    }

    public record DemandDto(String id, String caseId, String caseNumber, String hospitalName,
                            String surgeryDate, String itemType, String itemName,
                            int orderedQuantity, int shortQuantity, String status, String statusDescription,
                            String note, String fulfilmentReference, String raisedAt, String settledAt) {

        public static DemandDto of(DemandRequest d) {
            return new DemandDto(d.getId(), d.getCaseId(), d.getCaseNumber(), d.getHospitalName(),
                    d.getSurgeryDate().toString(), d.getItemType().name(), d.getItemName(),
                    d.getOrderedQuantity(), d.getShortQuantity(),
                    d.getStatus().name(), d.getStatus().description(),
                    d.getNote(), d.getFulfilmentReference(),
                    d.getRaisedAt().toString(),
                    d.getSettledAt() == null ? null : d.getSettledAt().toString());
        }
    }

    public record BillableDto(String id, String materialId, String description, int quantity,
                              BigDecimal unitPrice, BigDecimal lineTotal, String kind,
                              String currency, String sourceCurrency, BigDecimal sourceUnitPrice, BigDecimal exchangeRate) {
        public static BillableDto of(BillableUsage b) {
            return new BillableDto(b.getId(), b.getMaterialId(), b.getDescription(), b.getQuantity(),
                    b.getUnitPrice(), b.getLineTotal(), b.getKind().name(),
                    b.getCurrency(), b.getSourceCurrency(), b.getSourceUnitPrice(), b.getExchangeRate());
        }
    }

    public record EventDto(String id, String type, String fromStatus, String toStatus,
                           String actor, String detail, Instant occurredAt) {
        public static EventDto of(CaseEvent e) {
            return new EventDto(e.getId(), e.getType(),
                    e.getFromStatus() == null ? null : e.getFromStatus().name(),
                    e.getToStatus() == null ? null : e.getToStatus().name(),
                    e.getActor(), e.getDetail(), e.getOccurredAt());
        }
    }

    public record CaseDetail(
            CaseSummary summary,
            String notes,
            String goodsIssueDocument,
            String billingDocument,
            List<String> allowedTransitions,
            List<CaseKitDto> trays,
            List<BuildLineDto> buildLines,
            List<InspectionLineDto> inspectionLines,
            List<PendingDto> pendingReservations,
            List<DemandDto> demands,
            List<BillableDto> billableUsage,
            BigDecimal billableTotal,
            String billableCurrency,
            List<EventDto> timeline
    ) {
    }
}
