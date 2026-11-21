package com.medsetgo.api;

import com.medsetgo.api.dto.CaseDtos;
import com.medsetgo.api.dto.Requests;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.service.CaseService;
import com.medsetgo.domain.service.DemoControlService;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test affordances, mounted only when medsetgo.demo.allow-status-override is on.
 * Turn the property off and these routes do not exist at all.
 */
@com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DEMO_CONTROLS})
@RestController
@RequestMapping("/api/cases/{id}/demo")
@ConditionalOnProperty(name = "medsetgo.demo.allow-status-override", havingValue = "true")
public class DemoController {


    private final DemoControlService demo;
    private final CaseService service;

    public DemoController(DemoControlService demo, CaseService service) {
        this.demo = demo;
        this.service = service;
    }

    @PostMapping("/advance-to")
    public CaseDtos.CaseSummary advanceTo(@PathVariable String id, @Valid @RequestBody Requests.SetStatus body) {
        return summarise(demo.advanceTo(id, body.status(), actor(body)));
    }

    @PostMapping("/force-status")
    public CaseDtos.CaseSummary forceStatus(@PathVariable String id, @Valid @RequestBody Requests.SetStatus body) {
        return summarise(demo.forceStatus(id, body.status(), actor(body)));
    }

    private CaseDtos.CaseSummary summarise(SurgicalCase c) {
        return CaseDtos.CaseSummary.of(c, service.items(c.getId()), service.trays(c.getId()));
    }

    private String actor(Requests.SetStatus body) {
        return com.medsetgo.auth.CurrentUser.username();
    }
}
