package com.medsetgo.api;

import com.medsetgo.api.dto.CaseDtos;
import com.medsetgo.api.dto.Requests;
import com.medsetgo.domain.service.DemandService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The warehouse's queue of on-demand orders. Its own resource rather than a
 * sub-resource of a case, because the warehouse works it across all cases and
 * by surgery date, not case by case.
 */
@RestController
@RequestMapping("/api/demands")
public class DemandController {

    private final DemandService demands;

    public DemandController(DemandService demands) {
        this.demands = demands;
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DEMAND_VIEW, com.medsetgo.access.Permission.CASE_VIEW})
    @GetMapping
    public List<CaseDtos.DemandDto> list(@RequestParam(defaultValue = "true") boolean openOnly) {
        return demands.queue(openOnly).stream().map(CaseDtos.DemandDto::of).toList();
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DEMAND_FULFIL})
    @PostMapping("/{id}/acknowledge")
    public CaseDtos.DemandDto acknowledge(@PathVariable String id,
                                          @RequestBody(required = false) Requests.Actor body) {
        return CaseDtos.DemandDto.of(demands.acknowledge(id, actor(body == null ? null : body.actor())));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DEMAND_FULFIL})
    @PostMapping("/{id}/ready")
    public CaseDtos.DemandDto ready(@PathVariable String id,
                                    @RequestBody(required = false) Requests.FulfilDemand body) {
        return CaseDtos.DemandDto.of(demands.markReady(id,
                body == null ? null : body.note(),
                actor(body == null ? null : body.actor())));
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DEMAND_FULFIL})
    @PostMapping("/{id}/reject")
    public CaseDtos.DemandDto reject(@PathVariable String id, @Valid @RequestBody Requests.RejectDemand body) {
        return CaseDtos.DemandDto.of(demands.reject(id, body.reason(), actor(body.actor())));
    }

    private String actor(String actor) {
        return com.medsetgo.auth.CurrentUser.username();
    }
}
