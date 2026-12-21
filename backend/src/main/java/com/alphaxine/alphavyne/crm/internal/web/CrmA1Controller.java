package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.internal.service.CrmA1Flows;
import com.alphaxine.alphavyne.crm.internal.service.CrmA1Service;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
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

/** Wave A1 endpoints of CRM: SLA sweep, workload, quote hand-off, renewal run, mass update and CSV export. */
@RestController
@RequestMapping("/api/crm")
public class CrmA1Controller {
    private final CrmA1Flows a1;
    private final CrmA1Service svc;

    public CrmA1Controller(CrmA1Flows a1, CrmA1Service svc) { this.a1 = a1; this.svc = svc; }

    @PostMapping("/tickets/sla-sweep")
    @RequirePermission(CrmA1Types.P_SLA_SWEEP)
    public Map<String, Object> sweep() { return a1.slaSweep(CurrentUser.require()); }

    @GetMapping("/tickets/workload")
    @RequirePermission(CrmA1Types.P_WORKLOAD)
    public List<Map<String, Object>> workload() { return svc.workload(); }

    public record HandoffBody(String companyCode, String plant) {}

    @PostMapping("/quotes/{number}/handoff")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(CrmA1Types.P_QUOTE_HANDOFF)
    public Map<String, Object> handoff(@PathVariable("number") String number, @RequestBody HandoffBody b) { return a1.quoteHandoff(number, b.companyCode(), b.plant(), CurrentUser.require()); }

    @GetMapping("/renewals")
    @RequirePermission(CrmA1Types.P_RENEWAL_READ)
    public Map<String, Object> renewalPreview() { return a1.renewalRun(true, null, CurrentUser.require()); }

    public record RenewalBody(String stage) {}

    @PostMapping("/renewals/run")
    @RequirePermission(CrmA1Types.P_RENEWAL_RUN)
    public Map<String, Object> renewalRun(@RequestBody RenewalBody b) { return a1.renewalRun(false, b.stage(), CurrentUser.require()); }

    public record MassBody(String kind, List<String> numbers, String field, String value) {}

    @PostMapping("/records/mass-update")
    @RequirePermission(CrmA1Types.P_MASS_UPDATE)
    public Map<String, Object> mass(@RequestBody MassBody b) { return a1.massUpdate(b.kind(), b.numbers(), b.field(), b.value(), CurrentUser.require()); }

    @GetMapping("/records/export")
    @RequirePermission(CrmA1Types.P_EXPORT)
    public String export(@RequestParam("kind") String kind, @RequestParam(value = "columns", defaultValue = "name") List<String> columns) { return a1.exportCsv(kind, columns, CurrentUser.require()); }
}
