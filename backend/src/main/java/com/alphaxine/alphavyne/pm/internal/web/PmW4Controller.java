package com.alphaxine.alphavyne.pm.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.pm.api.PmPermissions;
import com.alphaxine.alphavyne.pm.api.PmW4;
import com.alphaxine.alphavyne.pm.internal.service.PmW4Flows;
import com.alphaxine.alphavyne.pm.internal.service.PmW4Reports;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W4 reads, printouts and the mass close of Plant Maintenance. */
@RestController
@RequestMapping("/api/pm/w4")
public class PmW4Controller {
    private final PmW4Reports reports;
    private final PmW4Flows flows;

    public PmW4Controller(PmW4Reports reports, PmW4Flows flows) { this.reports = reports; this.flows = flows; }

    private static LocalDate date(String s) {
        try { return s == null || s.isBlank() ? null : LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @GetMapping("/kpis")
    @RequirePermission(PmW4.P_REPORT)
    public Map<String, Object> kpis(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "asOf", required = false) String asOf) { return reports.kpis(date(from), date(to), date(asOf)); }

    @GetMapping("/failure-analysis")
    @RequirePermission(PmW4.P_REPORT)
    public Map<String, Object> failures(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) { return reports.failureAnalysis(date(from), date(to)); }

    @GetMapping("/overdue-notifications")
    @RequirePermission(PmW4.P_REPORT)
    public Map<String, Object> overdue(@RequestParam(name = "asOf", required = false) String asOf) { return reports.overdueNotifications(date(asOf)); }

    @GetMapping("/orders/{number}/cost-compare")
    @RequirePermission(PmW4.P_REPORT)
    public Map<String, Object> costCompare(@PathVariable("number") String number) { return reports.costCompare(number); }

    @GetMapping("/where-used/{material}")
    @RequirePermission(PmW4.P_WHERE_USED)
    public List<Map<String, Object>> whereUsed(@PathVariable("material") String material) { return reports.whereUsed(material); }

    @GetMapping("/equipment-search")
    @RequirePermission(PmW4.P_SEARCH)
    public List<Map<String, Object>> search(@RequestParam(name = "classCode", required = false) String classCode, @RequestParam(name = "characteristic", required = false) String characteristic, @RequestParam(name = "value", required = false) String value) { return reports.search(blank(classCode), blank(characteristic), blank(value)); }

    @GetMapping("/equipment/{number}/history")
    @RequirePermission(PmW4.P_SEARCH)
    public Map<String, Object> history(@PathVariable("number") String number) { return reports.history(number); }

    @GetMapping("/capacity")
    @RequirePermission(PmW4.P_CAPACITY)
    public List<Map<String, Object>> capacity(@RequestParam("from") String from, @RequestParam("to") String to) {
        LocalDate f = date(from), t = date(to);
        if (f == null || t == null || t.isBefore(f) || t.isAfter(f.plusDays(366))) throw new PlatformException.Invalid("Give a period of at most a year.");
        return reports.capacity(f, t);
    }

    @GetMapping("/orders/{number}/print")
    @RequirePermission(PmW4.P_ORDER_PRINT)
    public Map<String, Object> print(@PathVariable("number") String number, @RequestParam(name = "what", required = false) String what) {
        return Map.of("filename", number + ".pdf", "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(reports.print(number, what)));
    }

    public record SettleRequest(String company, String completedUntil) {}

    @PostMapping("/orders/settle-run")
    @RequirePermission(PmW4.P_SETTLE_RUN)
    public Map<String, Object> settleRun(@RequestBody SettleRequest r) { return flows.settleRun(r.company(), date(r.completedUntil()), CurrentUser.require()); }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }
}
