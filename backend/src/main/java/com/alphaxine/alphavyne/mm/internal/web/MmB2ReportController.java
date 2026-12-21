package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmB2;
import com.alphaxine.alphavyne.mm.internal.service.MmB2Reports;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 purchasing reports: read only. */
@RestController
@RequestMapping("/api/mm/b2/reports")
public class MmB2ReportController {
    private final MmB2Reports r;

    public MmB2ReportController(MmB2Reports r) { this.r = r; }

    static LocalDate date(String v, LocalDate dflt) {
        if (v == null || v.isBlank()) return dflt;
        try { return LocalDate.parse(v); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @GetMapping("/open-orders")
    @RequirePermission(MmB2.P_B2REPORT)
    public Map<String, Object> open(@RequestParam("company") String company, @RequestParam(name = "vendor", required = false) String vendor, @RequestParam(name = "asOf", required = false) String asOf) {
        return r.openLines(company, vendor, date(asOf, LocalDate.now()), false, CurrentUser.require());
    }

    @GetMapping("/overdue")
    @RequirePermission(MmB2.P_B2REPORT)
    public Map<String, Object> overdue(@RequestParam("company") String company, @RequestParam(name = "vendor", required = false) String vendor, @RequestParam(name = "asOf", required = false) String asOf) {
        return r.openLines(company, vendor, date(asOf, LocalDate.now()), true, CurrentUser.require());
    }

    @GetMapping("/order-history/{po}")
    @RequirePermission(MmB2.P_B2REPORT)
    public Map<String, Object> history(@PathVariable("po") String po) { return r.history(po, CurrentUser.require()); }

    @GetMapping("/asn/{asn}/receipt-draft")
    @RequirePermission(MmB2.P_B2REPORT)
    public Map<String, Object> receiptFromAsn(@PathVariable("asn") String asn) { return r.receiptFromAsn(asn, CurrentUser.require()); }

    @GetMapping("/spend")
    @RequirePermission(MmB2.P_B2REPORT)
    public Map<String, Object> spend(@RequestParam("company") String company, @RequestParam(name = "by", required = false) String by, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return r.spend(company, by, date(from, null), date(to, null), CurrentUser.require());
    }

    @GetMapping("/stock-on-date")
    @RequirePermission(MmB2.P_KEYDATE)
    public Map<String, Object> stock(@RequestParam(name = "plant", required = false) String plant, @RequestParam("asOf") String asOf) { return r.stockOn(plant, date(asOf, null), CurrentUser.require()); }

    @GetMapping("/duplicate-vendors")
    @RequirePermission(MmB2.P_DUPLICATES)
    public Map<String, Object> duplicates() { return r.duplicateVendors(CurrentUser.require()); }

    @GetMapping("/change-history")
    @RequirePermission(MmB2.P_HISTORY)
    public Map<String, Object> history(@RequestParam(name = "module", required = false) String module, @RequestParam(name = "objectType", required = false) String type, @RequestParam("objectId") String id) {
        return r.changeHistory(module, type, id, CurrentUser.require());
    }
}
