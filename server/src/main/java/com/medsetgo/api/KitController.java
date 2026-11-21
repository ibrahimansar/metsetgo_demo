package com.medsetgo.api;

import com.medsetgo.domain.model.KitInstance;
import com.medsetgo.domain.repo.KitInstanceRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.KITS_VIEW})
@RestController
@RequestMapping("/api/kits")
public class KitController {

    private final KitInstanceRepository kits;

    public KitController(KitInstanceRepository kits) {
        this.kits = kits;
    }

    @GetMapping
    public List<Dto> all() {
        return kits.findAllByOrderBySerialNumberAsc().stream().map(Dto::of).toList();
    }

    public record Dto(String id, String serialNumber, String kitTemplateId, String kitTemplateName,
                      String status, String currentLocation, int turnaroundDays) {
        static Dto of(KitInstance k) {
            return new Dto(k.getId(), k.getSerialNumber(), k.getKitTemplateId(), k.getKitTemplateName(),
                    k.getStatus().name(), k.getCurrentLocation(), k.getTurnaroundDays());
        }
    }
}
