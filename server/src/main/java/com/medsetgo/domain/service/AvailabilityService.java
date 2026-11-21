package com.medsetgo.domain.service;

import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.model.KitInstance;
import com.medsetgo.domain.model.KitInstanceStatus;
import com.medsetgo.domain.model.Reservation;
import com.medsetgo.domain.repo.KitInstanceRepository;
import com.medsetgo.domain.repo.ReservationRepository;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.StockSnapshot;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Availability is a projection MedsetGo owns, not an ERP ATP check. A kit is
 * blocked for the surgery window plus outbound transit plus return transit plus
 * re-sterilisation turnaround, and no ERP models that.
 */
@Service
public class AvailabilityService {

    /** Days the kit must be on site before the surgery. */
    public static final int OUTBOUND_TRANSIT_DAYS = 1;

    private final KitInstanceRepository kits;
    private final ReservationRepository reservations;
    private final MasterDataService masterData;

    public AvailabilityService(KitInstanceRepository kits, ReservationRepository reservations,
                               MasterDataService masterData) {
        this.kits = kits;
        this.reservations = reservations;
        this.masterData = masterData;
    }

    /**
     * How many units of one ordered line could actually be supplied for that
     * surgery window: free trays for a kit, mirrored stock for a material.
     *
     * The two halves answer the same question from different sources, which is
     * why they live together — the booking screen, the booking itself and the
     * warehouse queue must all agree on what "short" means.
     */
    public int freeUnits(CaseItemType itemType, String itemId, LocalDate surgeryDate) {
        if (itemType == CaseItemType.KIT) {
            KitTemplate template = masterData.requireKitTemplate(itemId);
            return (int) availability(template.id(), surgeryDate, template.turnaroundDays()).stream()
                    .filter(KitAvailability::available)
                    .count();
        }

        masterData.material(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown material: " + itemId));

        // Stock is mirrored from whatever the customer runs, so this is only ever
        // as fresh as the last sync; it is a guide, not a reservation.
        return masterData.stockSnapshot().stream()
                .filter(snapshot -> snapshot.materialId().equals(itemId))
                .mapToInt(StockSnapshot::available)
                .sum();
    }

    /** Units of an ordered line we cannot cover, which is what the warehouse is asked for. */
    public int shortfall(CaseItemType itemType, String itemId, int quantity, LocalDate surgeryDate) {
        return Math.max(0, quantity - freeUnits(itemType, itemId, surgeryDate));
    }

    public LocalDate blockedFrom(LocalDate surgeryDate) {
        return surgeryDate.minusDays(OUTBOUND_TRANSIT_DAYS);
    }

    public LocalDate blockedTo(LocalDate surgeryDate, int turnaroundDays) {
        return surgeryDate.plusDays(turnaroundDays);
    }

    public List<KitAvailability> availability(String kitTemplateId, LocalDate surgeryDate, int turnaroundDays) {
        LocalDate from = blockedFrom(surgeryDate);
        LocalDate to = blockedTo(surgeryDate, turnaroundDays);

        List<KitAvailability> result = new ArrayList<>();
        for (KitInstance kit : kits.findByKitTemplateId(kitTemplateId)) {
            Optional<Reservation> clash = reservations
                    .findByKitInstanceIdAndStatusNot(kit.getId(), Reservation.Status.RELEASED)
                    .stream()
                    .filter(r -> overlaps(r.getBlockedFrom(), r.getBlockedTo(), from, to))
                    .findFirst();

            // A quarantined kit is physically unfit to go out, however free its
            // calendar looks: it is short a line that is still being chased.
            boolean quarantined = kit.getStatus() == KitInstanceStatus.QUARANTINE;

            String blockedBy = quarantined
                    ? "Quarantined pending discrepancy resolution"
                    : clash.map(r -> r.getBlockedFrom() + " to " + r.getBlockedTo()).orElse(null);

            result.add(new KitAvailability(
                    kit.getId(),
                    kit.getSerialNumber(),
                    kit.getKitTemplateId(),
                    kit.getStatus().name(),
                    kit.getCurrentLocation(),
                    clash.isEmpty() && !quarantined,
                    clash.map(Reservation::getCaseId).orElse(null),
                    blockedBy));
        }
        return result;
    }

    public Optional<KitAvailability> firstAvailable(String kitTemplateId, LocalDate surgeryDate, int turnaroundDays) {
        return availability(kitTemplateId, surgeryDate, turnaroundDays).stream()
                .filter(KitAvailability::available)
                .findFirst();
    }

    private boolean overlaps(LocalDate aFrom, LocalDate aTo, LocalDate bFrom, LocalDate bTo) {
        return !aFrom.isAfter(bTo) && !bFrom.isAfter(aTo);
    }

    public record KitAvailability(
            String kitInstanceId,
            String serialNumber,
            String kitTemplateId,
            String kitStatus,
            String location,
            boolean available,
            String blockingCaseId,
            String blockedReason
    ) {
    }
}
