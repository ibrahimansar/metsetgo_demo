package com.medsetgo.api;

import com.medsetgo.api.dto.CaseDtos;
import com.medsetgo.api.dto.Requests;
import com.medsetgo.domain.model.BillableUsage;
import com.medsetgo.domain.model.CaseKit;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.BillableUsageRepository;
import com.medsetgo.domain.repo.InspectionLineRepository;
import com.medsetgo.domain.repo.PendingReservationRepository;
import com.medsetgo.domain.repo.SetBuildLineRepository;
import com.medsetgo.domain.repo.SurgicalCaseRepository;
import com.medsetgo.domain.service.CaseService;
import com.medsetgo.domain.service.DemandService;
import com.medsetgo.domain.service.LifecycleEngine;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/cases")
public class CaseController {


    private final CaseService service;
    private final LifecycleEngine lifecycle;
    private final SurgicalCaseRepository cases;
    private final SetBuildLineRepository buildLines;
    private final InspectionLineRepository inspectionLines;
    private final PendingReservationRepository pendings;
    private final BillableUsageRepository billables;
    private final DemandService demands;
    private final com.medsetgo.currency.CurrencyService currency;

    public CaseController(CaseService service, LifecycleEngine lifecycle, SurgicalCaseRepository cases,
                          SetBuildLineRepository buildLines, InspectionLineRepository inspectionLines,
                          PendingReservationRepository pendings, BillableUsageRepository billables,
                          DemandService demands, com.medsetgo.currency.CurrencyService currency) {
        this.currency = currency;
        this.service = service;
        this.lifecycle = lifecycle;
        this.cases = cases;
        this.buildLines = buildLines;
        this.inspectionLines = inspectionLines;
        this.pendings = pendings;
        this.billables = billables;
        this.demands = demands;
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.CASE_VIEW})
    @GetMapping
    public List<CaseDtos.CaseSummary> list(@RequestParam(required = false) List<CaseStatus> status) {
        List<SurgicalCase> found = (status == null || status.isEmpty())
                ? cases.findAllByOrderBySurgeryDateAsc()
                : cases.findByStatusInOrderBySurgeryDateAsc(status);
        return found.stream().map(this::summarise).toList();
    }

    private CaseDtos.CaseSummary summarise(SurgicalCase c) {
        return CaseDtos.CaseSummary.of(c, service.items(c.getId()), service.trays(c.getId()), demands.openFor(c.getId()).size());
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.CASE_VIEW})
    @GetMapping("/{id}")
    public CaseDtos.CaseDetail detail(@PathVariable String id) {
        SurgicalCase c = service.require(id);
        List<BillableUsage> usage = billables.findByCaseId(id);
        List<CaseKit> trays = service.trays(id);

        return new CaseDtos.CaseDetail(
                CaseDtos.CaseSummary.of(c, service.items(id), trays),
                c.getNotes(),
                c.getGoodsIssueDocument(),
                c.getBillingDocument(),
                lifecycle.allowedFrom(c.getStatus()).stream().map(Enum::name).sorted().toList(),
                trays.stream().map(CaseDtos.CaseKitDto::of).toList(),
                buildLines.findByCaseId(id).stream().map(CaseDtos.BuildLineDto::of).toList(),
                inspectionLines.findByCaseId(id).stream().map(CaseDtos.InspectionLineDto::of).toList(),
                pendings.findByCaseId(id).stream().map(CaseDtos.PendingDto::of).toList(),
                demands.forCase(id).stream().map(CaseDtos.DemandDto::of).toList(),
                usage.stream().map(CaseDtos.BillableDto::of).toList(),
                usage.stream().map(BillableUsage::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add),
                usage.stream().map(BillableUsage::getCurrency).filter(java.util.Objects::nonNull).findFirst()
                        .orElse(currency.baseCurrency(com.medsetgo.tenant.TenantContext.current())),
                lifecycle.timeline(id).stream().map(CaseDtos.EventDto::of).toList());
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.CASE_RESERVE})
    @PostMapping("/{id}/reserve")
    public CaseDtos.CaseSummary reserve(@PathVariable String id, @RequestBody(required = false) Requests.Reserve body) {
        return summarise(service.reserve(id, actor(body == null ? null : body.actor())));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.SET_BUILD})
    @PostMapping("/{id}/set-build/start")
    public CaseDtos.CaseSummary startBuild(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.startSetBuild(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.SET_BUILD})
    @PostMapping("/{id}/set-build/auto-pick")
    public List<CaseDtos.BuildLineDto> autoPick(@PathVariable String id) {
        return service.autoPick(id).stream().map(CaseDtos.BuildLineDto::of).toList();
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.SET_BUILD})
    @PutMapping("/{id}/set-build/lines/{lineId}")
    public CaseDtos.BuildLineDto updateBuildLine(@PathVariable String id, @PathVariable String lineId,
                                                 @RequestBody Requests.UpdateBuildLine body) {
        return CaseDtos.BuildLineDto.of(
                service.updateBuildLine(lineId, body.pickedQuantity(), body.lotNumber(), body.expiryDate()));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.SET_BUILD})
    @PostMapping("/{id}/set-build/complete")
    public CaseDtos.CaseSummary completeBuild(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.completeSetBuild(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DISPATCH})
    @PostMapping("/{id}/dispatch")
    public CaseDtos.CaseSummary dispatch(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.dispatch(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DISPATCH})
    @PostMapping("/{id}/deliver")
    public CaseDtos.CaseSummary deliver(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.markDelivered(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.RETURN_INSPECT})
    @PostMapping("/{id}/return")
    public CaseDtos.CaseSummary receiveReturn(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.receiveReturn(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.RETURN_INSPECT})
    @PostMapping("/{id}/inspection/start")
    public CaseDtos.CaseSummary startInspection(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.startInspection(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.RETURN_INSPECT})
    @PutMapping("/{id}/inspection/lines/{lineId}")
    public CaseDtos.InspectionLineDto updateInspectionLine(@PathVariable String id, @PathVariable String lineId,
                                                           @RequestBody Requests.UpdateInspectionLine body) {
        return CaseDtos.InspectionLineDto.of(service.updateInspectionLine(
                lineId, body.returnedQuantity(), body.consumedQuantity(), body.damagedQuantity()));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.RETURN_INSPECT})
    @PostMapping("/{id}/inspection/complete")
    public CaseDtos.CaseSummary completeInspection(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.completeInspection(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.INVOICE})
    @PostMapping("/{id}/invoice")
    public CaseDtos.CaseSummary invoice(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.invoice(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.INVOICE})
    @PostMapping("/{id}/close")
    public CaseDtos.CaseSummary close(@PathVariable String id, @RequestBody(required = false) Requests.Actor body) {
        return summarise(service.close(id, actor(body)));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.CASE_CANCEL})
    @PostMapping("/{id}/cancel")
    public CaseDtos.CaseSummary cancel(@PathVariable String id, @RequestBody(required = false) Requests.Cancel body) {
        String reason = body == null || body.reason() == null ? "Cancelled by user" : body.reason();
        return summarise(service.cancel(id, reason, actor(body == null ? null : body.actor())));
    }

    private String actor(Requests.Actor body) {
        return com.medsetgo.auth.CurrentUser.username();
    }

    private String actor(String ignored) {
        return com.medsetgo.auth.CurrentUser.username();
    }
}
