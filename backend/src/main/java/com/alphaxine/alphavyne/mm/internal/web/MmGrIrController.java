package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.internal.service.GrIrReport;
import com.alphaxine.alphavyne.mm.internal.service.ServiceSuspenseReport;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The GR/IR balance report (WP-05): read only. */
@RestController
@RequestMapping("/api/mm")
public class MmGrIrController {
    private final GrIrReport report;
    private final ServiceSuspenseReport suspense;

    public MmGrIrController(GrIrReport report, ServiceSuspenseReport suspense) { this.report = report; this.suspense = suspense; }

    @GetMapping("/grir")
    @RequirePermission(MmPermissions.GRIR_READ)
    public Map<String, Object> grir(@RequestParam("company") String company, @RequestParam("asOf") String asOf, @RequestParam(name = "vendor", required = false) String vendor, @RequestParam(name = "kind", required = false) String kind) {
        LocalDate d;
        try { d = LocalDate.parse(asOf); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("The as-of date looks like 2026-11-30."); }
        return report.report(company, d, vendor, kind, CurrentUser.require());
    }

    /** Weekly report of unmapped service spend (A-764): service receipts without a service type, posted to SERVICE_SUSPENSE. Read only. */
    @GetMapping("/service-suspense")
    @RequirePermission(MmPermissions.GRIR_READ)
    public Map<String, Object> serviceSuspense(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to) {
        LocalDate f, t;
        try { f = LocalDate.parse(from); t = LocalDate.parse(to); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("The dates look like 2026-11-30."); }
        return suspense.report(company, f, t, CurrentUser.require());
    }
}
