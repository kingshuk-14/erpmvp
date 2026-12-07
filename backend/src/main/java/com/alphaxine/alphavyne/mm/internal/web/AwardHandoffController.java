package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.internal.service.AwardHandoffService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Award hand-off, price-condition lookup and scheduling-agreement release (SRC-009, SRC-013). */
@RestController
@RequestMapping("/api/mm")
public class AwardHandoffController {
    public record Release(String plant, String upTo) {}

    private final AwardHandoffService handoff;

    public AwardHandoffController(AwardHandoffService handoff) { this.handoff = handoff; }

    @PostMapping("/awards/{event}/handoff")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmAwardTypes.P_HANDOFF)
    public Map<String, Object> handOff(@PathVariable("event") String event) {
        AwardHandoffService.Handoff h = handoff.handOff(event, CurrentUser.require());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("event", h.event()); out.put("alreadyDone", h.alreadyDone()); out.put("priceConditions", h.priceConditions().stream().map(Doc::number).toList());
        out.put("vendorData", h.vendorData() == null ? null : h.vendorData().number());
        return out;
    }

    @GetMapping("/price-conditions/price")
    @RequirePermission("mm.pricecond.read")
    public Map<String, Object> price(@RequestParam("vendor") String vendor, @RequestParam("material") String material, @RequestParam("qty") String qty,
                                     @RequestParam(name = "plant", required = false) String plant, @RequestParam(name = "date", required = false) String date) {
        return handoff.priceFor(vendor, material, qty, plant, date == null ? LocalDate.now() : LocalDate.parse(date), CurrentUser.require());
    }

    @PostMapping("/agreements/{contract}/release")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmAwardTypes.P_RELEASE_SCHEDULE)
    public Doc release(@PathVariable("contract") String contract, @RequestBody Release r) {
        return handoff.releaseSchedule(contract, r.plant(), r.upTo() == null ? LocalDate.now() : LocalDate.parse(r.upTo()), CurrentUser.require());
    }
}
