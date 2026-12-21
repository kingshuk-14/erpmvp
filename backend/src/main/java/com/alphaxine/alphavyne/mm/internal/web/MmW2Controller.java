package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.mm.internal.service.MmW2Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W2 Materials reads: MSME overdue invoices. */
@RestController
@RequestMapping("/api/mm/w2")
public class MmW2Controller {
    private final MmW2Service svc;

    public MmW2Controller(MmW2Service svc) { this.svc = svc; }

    @GetMapping("/msme/overdue")
    @RequirePermission(MmW2.P_MSME_REPORT)
    public Map<String, Object> msme(@RequestParam("company") String company, @RequestParam("asOf") String asOf) {
        LocalDate d;
        try { d = LocalDate.parse(asOf); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("The as-of date looks like 2026-11-30."); }
        return svc.msmeOverdue(company, d);
    }

    public record MassBody(String plant, String field, Object value, List<String> materials, boolean dryRun) {}
    public record PlanBody(String companyCode, String plant, String currency) {}

    @PostMapping("/masschange")
    @RequirePermission(MmW2.P_MASS_CHANGE)
    public Map<String, Object> mass(@RequestBody MassBody b) { return svc.massChange(b.plant(), b.field(), b.value(), b.materials(), b.dryRun(), CurrentUser.require()); }

    @GetMapping("/batches/determine")
    @RequirePermission(MmW2.P_BATCH_DETERMINE)
    public Object determine(@RequestParam("material") String material, @RequestParam("plant") String plant, @RequestParam("on") String on) { return svc.determineBatches(material, plant, LocalDate.parse(on)); }

    @GetMapping("/schedules/overdue")
    @RequirePermission(MmW2.P_SCHEDULE_REPORT)
    public Map<String, Object> overdue(@RequestParam("company") String company, @RequestParam("asOf") String asOf) { return svc.scheduleOverdue(company, LocalDate.parse(asOf)); }

    @PostMapping("/plan/requisitions")
    @RequirePermission(MmW2.P_PLAN_PR)
    public Map<String, Object> plan(@RequestBody PlanBody b) { return svc.planRequisitions(b.companyCode(), b.plant(), b.currency(), CurrentUser.require()); }
}
