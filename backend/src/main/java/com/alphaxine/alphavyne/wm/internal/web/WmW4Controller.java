package com.alphaxine.alphavyne.wm.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.wm.api.WmW4;
import com.alphaxine.alphavyne.wm.internal.service.WmW4Reports;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W4 reads and printouts of Warehouse Management. Plants outside the caller's scope are refused. */
@RestController
@RequestMapping("/api/wm/w4")
public class WmW4Controller {
    private final WmW4Reports reports;

    public WmW4Controller(WmW4Reports reports) { this.reports = reports; }

    private static void plant(Principal p, String plant) {
        if (plant == null || plant.isBlank()) throw new PlatformException.Invalid("Plant is required.");
        if (!p.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
    }

    private static LocalDate date(String s) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @GetMapping("/reconciliation")
    @RequirePermission(WmW4.P_REPORT)
    public Map<String, Object> reconcile(@RequestParam("plant") String plant, @RequestParam("storageLocation") String sloc) { plant(CurrentUser.require(), plant); return reports.reconcile(plant, sloc); }

    @GetMapping("/monitor")
    @RequirePermission(WmW4.P_REPORT)
    public Map<String, Object> monitor(@RequestParam("plant") String plant, @RequestParam("storageLocation") String sloc) { plant(CurrentUser.require(), plant); return reports.monitor(plant, sloc); }

    @GetMapping("/count-due")
    @RequirePermission(WmW4.P_REPORT)
    public List<Map<String, Object>> countDue(@RequestParam("plant") String plant, @RequestParam("storageLocation") String sloc) { plant(CurrentUser.require(), plant); return reports.countDue(plant, sloc); }

    @GetMapping("/kpis")
    @RequirePermission(WmW4.P_REPORT)
    public Map<String, Object> kpis(@RequestParam("plant") String plant, @RequestParam("storageLocation") String sloc, @RequestParam("from") String from, @RequestParam("to") String to) {
        plant(CurrentUser.require(), plant);
        return reports.kpis(plant, sloc, date(from), date(to));
    }

    @GetMapping("/print")
    @RequirePermission(WmW4.P_PRINT)
    public Map<String, Object> print(@RequestParam("what") String what, @RequestParam("plant") String plant, @RequestParam("storageLocation") String sloc, @RequestParam(name = "reference", required = false) String reference,
            @RequestParam(name = "blind", defaultValue = "false") boolean blind) {
        plant(CurrentUser.require(), plant);
        return Map.of("filename", what.toLowerCase() + "-" + plant + "-" + sloc + ".pdf", "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(reports.print(what, plant, sloc, reference == null || reference.isBlank() ? null : reference, blind)));
    }
}
