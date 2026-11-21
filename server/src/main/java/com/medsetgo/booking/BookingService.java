package com.medsetgo.booking;

import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.audit.AuditAction;
import com.medsetgo.audit.AuditService;
import com.medsetgo.audit.Changes;
import com.medsetgo.auth.CurrentUser;
import com.medsetgo.domain.event.BookingCreated;
import com.medsetgo.domain.model.CaseItem;
import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.model.CaseKit;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.SurgicalCaseRepository;
import com.medsetgo.domain.service.CaseService;
import com.medsetgo.domain.service.DemandService;
import com.medsetgo.domain.service.MasterDataService;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.tenant.TenantContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Bookings: the rep's order. A booking is placed in one go and immediately
 * split into one reservation per item, each of which customer service then
 * works on its own — the way an online order of three things ships as three
 * parcels.
 */
@Service
public class BookingService {

    static final int MAX_LEAD_DAYS = 60;
    static final Set<CaseStatus> CANCELLABLE = EnumSet.of(CaseStatus.BOOKED, CaseStatus.RESERVED,
            CaseStatus.IN_SET_BUILD, CaseStatus.READY_FOR_DISPATCH);

    private final BookingRepository bookings;
    private final BookingSettingsRepository settings;
    private final SurgicalCaseRepository reservations;
    private final CaseService cases;
    private final DemandService demands;
    private final MasterDataService masterData;
    private final ApplicationEventPublisher events;
    private final AuditService audit;

    public BookingService(BookingRepository bookings, BookingSettingsRepository settings, SurgicalCaseRepository reservations,
                          CaseService cases, DemandService demands, MasterDataService masterData,
                          ApplicationEventPublisher events, AuditService audit) {
        this.bookings = bookings;
        this.settings = settings;
        this.reservations = reservations;
        this.cases = cases;
        this.demands = demands;
        this.masterData = masterData;
        this.events = events;
        this.audit = audit;
    }

    // ------------------------------------------------------------------- views

    public record Line(CaseItemType itemType, String itemId, int quantity) {
    }

    public record BookingRequest(String hospitalId, String surgeonId, String repId, String patientName, String patientId,
                                 String reference, LocalDate surgeryDate, LocalDate deliveryDate, List<Line> items) {
    }

    /** One reservation inside a booking, described in both vocabularies. */
    public record ReservationLine(String id, String reservationNumber, String itemName, String itemKind, int quantity,
                                  String status, String stage, String stageLabel, String repStatus, String repStatusLabel,
                                  int trayCount, int reservedTrays, int openDemands) {
    }

    public record BookingView(String id, String bookingNumber, String hospitalName, String surgeonName, String repId, String repName,
                              String patientName, String patientId, String reference, LocalDate surgeryDate, LocalDate deliveryDate,
                              String status, String statusLabel, String statusDescription, String bookedBy, Instant createdAt,
                              boolean cancellable, List<ReservationLine> reservations) {
    }

    // ----------------------------------------------------------------- placing

    @Transactional
    public BookingView create(BookingRequest r, String actor) {
        if (r.surgeryDate() == null) throw new ApiErrors.BadRequest("Surgery date is required");
        if (r.items() == null || r.items().isEmpty()) throw new ApiErrors.BadRequest("Add at least one kit or item");
        LocalDate delivery = r.deliveryDate() != null ? r.deliveryDate() : r.surgeryDate().minusDays(leadDays());
        if (delivery.isAfter(r.surgeryDate())) {
            throw new ApiErrors.BadRequest("Delivery date %s is after the surgery date %s".formatted(delivery, r.surgeryDate()));
        }
        PartnerRef hospital = partner(r.hospitalId(), "hospital");
        PartnerRef surgeon = partner(r.surgeonId(), "surgeon");
        PartnerRef rep = partner(r.repId(), "representative");

        Booking booking = bookings.save(new Booking(nextNumber(), hospital.id(), hospital.name(), surgeon.id(), surgeon.name(),
                rep.id(), rep.name(), trim(r.patientName()), trim(r.patientId()), trim(r.reference()),
                r.surgeryDate(), delivery, actor));

        // One reservation per distinct item: two lines of the same thing are one parcel.
        Map<String, Line> merged = new LinkedHashMap<>();
        for (Line line : r.items()) {
            if (line == null || line.itemId() == null || line.itemId().isBlank()) throw new ApiErrors.BadRequest("Every line needs an item");
            if (line.quantity() < 1) throw new ApiErrors.BadRequest("Quantity must be at least 1");
            merged.merge(line.itemType() + ":" + line.itemId(), line,
                    (a, b) -> new Line(a.itemType(), a.itemId(), a.quantity() + b.quantity()));
        }
        for (Line line : merged.values()) {
            cases.book(hospital.id(), surgeon.id(), rep.id(),
                    List.of(new CaseService.ItemRequest(line.itemType(), line.itemId(), line.quantity())),
                    r.surgeryDate(), booking.getReference(), actor, booking);
        }
        events.publishEvent(new BookingCreated(TenantContext.current(), booking.getId(), actor));
        return view(booking);
    }

    @Transactional
    public BookingView cancel(String bookingId, String reason, String actor) {
        Booking booking = require(bookingId);
        List<SurgicalCase> open = reservationsOf(bookingId).stream().filter(c -> CANCELLABLE.contains(c.getStatus())).toList();
        if (open.isEmpty()) {
            throw new IllegalStateException("Nothing on booking %s can be cancelled any more: it has shipped".formatted(booking.getBookingNumber()));
        }
        String why = reason == null || reason.isBlank() ? "Booking cancelled" : reason.trim();
        open.forEach(c -> cases.cancel(c.getId(), why, actor));
        return view(booking);
    }

    // ----------------------------------------------------------------- reading

    public List<BookingView> list() {
        Map<String, List<SurgicalCase>> byBooking = reservations.findAll().stream()
                .filter(c -> c.getBookingId() != null)
                .collect(Collectors.groupingBy(SurgicalCase::getBookingId));
        Map<String, MaterialRef> materials = materials();
        return bookings.findAllByOrderBySurgeryDateAsc().stream()
                .map(b -> view(b, byBooking.getOrDefault(b.getId(), List.of()), materials))
                .toList();
    }

    public BookingView get(String id) {
        return view(require(id));
    }

    public Booking require(String id) {
        return bookings.findById(id).orElseThrow(() -> new ApiErrors.NotFound("Booking not found"));
    }

    public List<SurgicalCase> reservationsOf(String bookingId) {
        return reservations.findAll().stream().filter(c -> bookingId.equals(c.getBookingId()))
                .sorted((a, b) -> a.getCaseNumber().compareTo(b.getCaseNumber())).toList();
    }

    public BookingStatus status(String bookingId) {
        return BookingStatus.of(reservationsOf(bookingId).stream().map(SurgicalCase::getStatus).toList());
    }

    private BookingView view(Booking b) {
        return view(b, reservationsOf(b.getId()), materials());
    }

    private BookingView view(Booking b, List<SurgicalCase> rs, Map<String, MaterialRef> materials) {
        List<SurgicalCase> sorted = rs.stream().sorted((x, y) -> x.getCaseNumber().compareTo(y.getCaseNumber())).toList();
        BookingStatus status = BookingStatus.of(sorted.stream().map(SurgicalCase::getStatus).toList());
        List<ReservationLine> lines = sorted.stream().map(c -> line(c, materials)).toList();
        boolean cancellable = sorted.stream().anyMatch(c -> CANCELLABLE.contains(c.getStatus()));
        return new BookingView(b.getId(), b.getBookingNumber(), b.getHospitalName(), b.getSurgeonName(), b.getRepId(), b.getRepName(),
                b.getPatientName(), b.getPatientId(), b.getReference(), b.getSurgeryDate(), b.getDeliveryDate(),
                status.name(), status.getLabel(), status.getDescription(), b.getBookedBy(), b.getCreatedAt(), cancellable, lines);
    }

    private ReservationLine line(SurgicalCase c, Map<String, MaterialRef> materials) {
        List<CaseItem> items = cases.items(c.getId());
        List<CaseKit> trays = cases.trays(c.getId());
        CaseItem first = items.isEmpty() ? null : items.get(0);
        String kind = first == null ? "—" : kindOf(first, materials);
        String name = items.stream().map(CaseItem::getItemName).collect(Collectors.joining(", "));
        int quantity = items.stream().mapToInt(CaseItem::getQuantity).sum();
        ReservationStage stage = ReservationStage.of(c.getStatus());
        BookingStatus rep = BookingStatus.of(c.getStatus());
        return new ReservationLine(c.getId(), c.getCaseNumber(), name, kind, quantity, c.getStatus().name(),
                stage.name(), stage.getLabel(), rep.name(), rep.getLabel(), trays.size(),
                (int) trays.stream().filter(t -> t.getKitInstanceId() != null).count(), demands.openFor(c.getId()).size());
    }

    /** KIT, IMPLANT or INSTRUMENT: the three kinds of thing a rep orders. */
    public static String kindOf(CaseItem item, Map<String, MaterialRef> materials) {
        if (item.getItemType() == CaseItemType.KIT) return "KIT";
        if (!"MATERIAL".equals(item.getItemKind())) return item.getItemKind();
        MaterialRef m = materials.get(item.getItemId());
        return m == null ? "MATERIAL" : m.type().name();
    }

    public Map<String, MaterialRef> materials() {
        try {
            return masterData.materials().stream().collect(Collectors.toMap(MaterialRef::id, Function.identity(), (a, b) -> a));
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    // ---------------------------------------------------------------- settings

    public record SettingsView(int deliveryLeadDays, Instant updatedAt, String updatedBy) {
    }

    public int leadDays() {
        return leadDays(TenantContext.current());
    }

    public int leadDays(String tenantId) {
        return settings.findById(tenantId).map(BookingSettings::getDeliveryLeadDays).orElse(2);
    }

    public SettingsView settings(String tenantId) {
        return settings.findById(tenantId).map(s -> new SettingsView(s.getDeliveryLeadDays(), s.getUpdatedAt(), s.getUpdatedBy()))
                .orElse(new SettingsView(2, null, null));
    }

    @Transactional
    public SettingsView updateLeadDays(String tenantId, Integer days) {
        if (days == null || days < 0 || days > MAX_LEAD_DAYS) {
            throw new ApiErrors.BadRequest("Delivery lead time must be between 0 and %d days".formatted(MAX_LEAD_DAYS));
        }
        BookingSettings s = settings.findById(tenantId).orElseGet(() -> new BookingSettings(tenantId, 2));
        int before = s.getDeliveryLeadDays();
        s.setDeliveryLeadDays(days, CurrentUser.username());
        settings.save(s);
        if (before != days) {
            audit.record(tenantId, AuditAction.BOOKING_SETTINGS_CHANGED, AuditService.Target.of("SETTINGS", "booking", "Booking"),
                    "Delivery is now proposed %d day(s) before surgery".formatted(days),
                    Changes.start().field("deliveryLeadDays", before, days));
        }
        return settings(tenantId);
    }

    // ------------------------------------------------------------------ helpers

    private PartnerRef partner(String id, String what) {
        if (id == null || id.isBlank()) throw new ApiErrors.BadRequest("Choose a " + what);
        try {
            return masterData.requirePartner(id);
        } catch (IllegalArgumentException e) {
            throw new ApiErrors.BadRequest("Unknown " + what + " " + id);
        }
    }

    private String nextNumber() {
        int year = Year.now().getValue();
        long n = bookings.count() + 1;
        String candidate = "BKG-%d-%04d".formatted(year, n);
        while (bookings.existsByBookingNumber(candidate)) candidate = "BKG-%d-%04d".formatted(year, ++n);
        return candidate;
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
