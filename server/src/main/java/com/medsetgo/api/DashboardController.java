package com.medsetgo.api;

import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.KitInstanceStatus;
import com.medsetgo.domain.model.PendingReservation;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.KitInstanceRepository;
import com.medsetgo.domain.repo.PendingReservationRepository;
import com.medsetgo.domain.repo.SurgicalCaseRepository;
import com.medsetgo.domain.service.CaseService;
import com.medsetgo.domain.service.DemandService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@com.medsetgo.access.RequiresPermission
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final SurgicalCaseRepository cases;
    private final KitInstanceRepository kits;
    private final PendingReservationRepository pendings;

    private final CaseService caseService;
    private final DemandService demands;

    public DashboardController(SurgicalCaseRepository cases, KitInstanceRepository kits,
                               PendingReservationRepository pendings, CaseService caseService,
                               DemandService demands) {
        this.cases = cases;
        this.kits = kits;
        this.pendings = pendings;
        this.caseService = caseService;
        this.demands = demands;
    }

    @GetMapping
    public Response load() {
        List<SurgicalCase> all = cases.findAllByOrderBySurgeryDateAsc();

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (CaseStatus status : CaseStatus.values()) {
            byStatus.put(status.name(), all.stream().filter(c -> c.getStatus() == status).count());
        }

        Map<String, Long> kitsByStatus = new LinkedHashMap<>();
        var allKits = kits.findAll();
        for (KitInstanceStatus status : KitInstanceStatus.values()) {
            kitsByStatus.put(status.name(), allKits.stream().filter(k -> k.getStatus() == status).count());
        }

        LocalDate today = LocalDate.now();
        List<CaseStatus> live = List.of(CaseStatus.BOOKED, CaseStatus.RESERVED, CaseStatus.IN_SET_BUILD,
                CaseStatus.READY_FOR_DISPATCH, CaseStatus.DISPATCHED, CaseStatus.AT_HOSPITAL);

        return new Response(
                all.size(),
                allKits.size(),
                pendings.findByStatusNotOrderByRaisedAtAsc(PendingReservation.Status.RESOLVED).size(),
                demands.openCount(),
                all.stream()
                        .filter(c -> live.contains(c.getStatus()))
                        .filter(c -> !c.getSurgeryDate().isBefore(today) && c.getSurgeryDate().isBefore(today.plusDays(8)))
                        .count(),
                byStatus,
                kitsByStatus,
                all.stream()
                        .filter(c -> live.contains(c.getStatus()))
                        .limit(8)
                        .map(c -> com.medsetgo.api.dto.CaseDtos.CaseSummary.of(c, caseService.items(c.getId()), caseService.trays(c.getId())))
                        .toList());
    }

    public record Response(
            long totalCases,
            long totalKits,
            long openPendingReservations,
            long openDemands,
            long surgeriesNextSevenDays,
            Map<String, Long> casesByStatus,
            Map<String, Long> kitsByStatus,
            List<com.medsetgo.api.dto.CaseDtos.CaseSummary> upcoming
    ) {
    }
}
