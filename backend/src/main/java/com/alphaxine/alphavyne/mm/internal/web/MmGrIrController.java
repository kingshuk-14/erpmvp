package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.internal.service.GrIrReport;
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

    public MmGrIrController(GrIrReport report) { this.report = report; }

    @GetMapping("/grir")
    @RequirePermission(MmPermissions.GRIR_READ)
    public Map<String, Object> grir(@RequestParam("company") String company, @RequestParam("asOf") String asOf, @RequestParam(name = "vendor", required = false) String vendor, @RequestParam(name = "kind", required = false) String kind) {
        LocalDate d;
        try { d = LocalDate.parse(asOf); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("The as-of date looks like 2026-11-30."); }
        return report.report(company, d, vendor, kind, CurrentUser.require());
    }
}
