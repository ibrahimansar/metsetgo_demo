package com.medsetgo.api;

import com.medsetgo.domain.model.CaseItemType;
import com.medsetgo.domain.service.AvailabilityService;
import com.medsetgo.domain.service.MasterDataService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Answers one question per ordered line: can we supply this, yes or no.
 *
 * Deliberately a bare boolean. A booking can go ahead regardless — anything
 * short is ordered from the warehouse on demand — so the reason a line is
 * short is the warehouse's problem, not something to put in front of a
 * representative.
 */
@com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.CASE_BOOK})
@RestController
@RequestMapping("/api/availability")
public class AvailabilityController {

    private final AvailabilityService availability;
    private final MasterDataService masterData;

    public AvailabilityController(AvailabilityService availability, MasterDataService masterData) {
        this.availability = availability;
        this.masterData = masterData;
    }

    @PostMapping("/check")
    public List<ItemAvailability> check(@Valid @RequestBody Request request) {
        return request.items().stream()
                .map(item -> new ItemAvailability(
                        item.itemType(),
                        item.itemId(),
                        nameOf(item),
                        item.quantity(),
                        availability.shortfall(item.itemType(), item.itemId(),
                                item.quantity(), request.surgeryDate()) == 0))
                .toList();
    }

    private String nameOf(Item item) {
        return item.itemType() == CaseItemType.KIT
                ? masterData.requireKitTemplate(item.itemId()).name()
                : masterData.material(item.itemId())
                        .orElseThrow(() -> new IllegalArgumentException("Unknown material: " + item.itemId()))
                        .name();
    }

    public record Item(@NotNull CaseItemType itemType, String itemId, int quantity) {
    }

    public record Request(@NotNull LocalDate surgeryDate, @NotEmpty @Valid List<Item> items) {
    }

    public record ItemAvailability(CaseItemType itemType, String itemId, String itemName,
                                   int quantity, boolean available) {
    }
}
