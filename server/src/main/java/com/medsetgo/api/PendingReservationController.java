package com.medsetgo.api;

import com.medsetgo.api.dto.CaseDtos;
import com.medsetgo.api.dto.Requests;
import com.medsetgo.domain.model.PendingReservation;
import com.medsetgo.domain.repo.PendingReservationRepository;
import com.medsetgo.domain.service.CaseService;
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
 * The hanging step. Deliberately its own resource rather than a sub-resource of
 * a case, because the warehouse works this as a queue across all cases.
 */
@RestController
@RequestMapping("/api/pending-reservations")
public class PendingReservationController {

    private final PendingReservationRepository pendings;
    private final CaseService service;

    public PendingReservationController(PendingReservationRepository pendings, CaseService service) {
        this.pendings = pendings;
        this.service = service;
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.PENDING_VIEW})
    @GetMapping
    public List<CaseDtos.PendingDto> list(@RequestParam(defaultValue = "true") boolean openOnly) {
        List<PendingReservation> found = openOnly
                ? pendings.findByStatusNotOrderByRaisedAtAsc(PendingReservation.Status.RESOLVED)
                : pendings.findAllByOrderByRaisedAtDesc();
        return found.stream().map(CaseDtos.PendingDto::of).toList();
    }

    @com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.PENDING_RESOLVE})
    @PostMapping("/{id}/respond")
    public CaseDtos.PendingDto respond(@PathVariable String id, @Valid @RequestBody Requests.RespondToPending body) {
        String actor = com.medsetgo.auth.CurrentUser.username();
        return CaseDtos.PendingDto.of(service.respondToPending(id, body.response(), body.note(), actor));
    }
}
