package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcW1;
import com.alphaxine.alphavyne.src.internal.service.SrcW1Service;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W1 reads of Sourcing: technical-only bid view, award optimiser proposal, supplier survey scores, rate-card consumption, spend by cost object. Read-only. */
@RestController
@RequestMapping("/api/src/w1")
public class SrcW1Controller {
    private final SrcW1Service svc;

    public SrcW1Controller(SrcW1Service svc) { this.svc = svc; }

    @GetMapping("/events/{number}/technical-view")
    @RequirePermission(SrcW1.P_TECH_VIEW)
    public Map<String, Object> technical(@PathVariable("number") String number) { return svc.technicalView(number); }

    @GetMapping("/events/{number}/optimise")
    @RequirePermission(SrcW1.P_OPTIMISE)
    public Map<String, Object> optimise(@PathVariable("number") String number, @RequestParam(value = "maxShareBp", defaultValue = "10000") long maxShareBp, @RequestParam(value = "maxSuppliers", defaultValue = "0") long maxSuppliers) { return svc.optimise(number, maxShareBp, maxSuppliers); }

    @GetMapping("/survey-scores")
    @RequirePermission(SrcW1.P_SURVEY_SCORES)
    public Map<String, Object> surveys(@RequestParam(value = "vendor", required = false) String vendor) { return svc.surveyScores(vendor); }

    @GetMapping("/contracts/{number}/consumption")
    @RequirePermission(SrcW1.P_CONSUMPTION)
    public Map<String, Object> consumption(@PathVariable("number") String number) { return svc.contractConsumption(number); }

    @GetMapping("/spend/cost-objects")
    @RequirePermission(SrcW1.P_COST_OBJECT_SPEND)
    public Map<String, Object> costObjects(@RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "type", required = false) String type, @RequestParam(value = "costObject", required = false) String costObject) { return svc.costObjectSpend(from, to, type, costObject); }
}
