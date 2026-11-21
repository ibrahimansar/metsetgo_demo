package com.medsetgo.api;

import com.medsetgo.domain.service.MasterDataService;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.integration.model.PartnerType;
import com.medsetgo.integration.model.StockSnapshot;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Read-only passthrough to mirrored data. Note there is no POST here: MedsetGo
 * never edits the customer's master data.
 */
@com.medsetgo.access.RequiresPermission
@RestController
@RequestMapping("/api/master")
public class MasterDataController {

    private final MasterDataService masterData;

    public MasterDataController(MasterDataService masterData) {
        this.masterData = masterData;
    }

    @GetMapping("/kit-templates")
    public List<KitTemplate> kitTemplates() {
        return masterData.kitTemplates();
    }

    @GetMapping("/kit-templates/{id}")
    public KitTemplate kitTemplate(@org.springframework.web.bind.annotation.PathVariable String id) {
        return masterData.requireKitTemplate(id);
    }

    @GetMapping("/materials")
    public List<MaterialRef> materials() {
        return masterData.materials();
    }

    @GetMapping("/partners")
    public List<PartnerRef> partners(@RequestParam(required = false) PartnerType type) {
        return masterData.partners(type);
    }

    @GetMapping("/stock")
    public List<StockSnapshot> stock() {
        return masterData.stockSnapshot();
    }
}
