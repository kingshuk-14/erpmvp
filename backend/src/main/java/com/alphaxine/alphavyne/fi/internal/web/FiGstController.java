package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.fi.api.GstApi;
import com.alphaxine.alphavyne.fi.internal.service.GstReportService;
import com.alphaxine.alphavyne.fi.internal.service.GstStatusService;
import com.alphaxine.alphavyne.fi.internal.service.TaxService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GST determination (A-1303): status, configuration check, a determination preview (posts nothing) and the read-only ITC workings and tax liability register with CSV export. */
@RestController
@RequestMapping("/api/finance/a2/gst")
public class FiGstController {
    public record Line(Integer lineNo, String itemKey, String hsn, String taxCode, Long base) {}

    public record DetermineRequest(String companyCode, String direction, String date, String partner, String supplyType, Boolean reverseCharge, String placeOfSupply, String shipToState, String registration, List<Line> lines) {}

    private final GstStatusService status;
    private final GstApi gst;
    private final GstReportService reports;

    public FiGstController(GstStatusService status, GstApi gst, GstReportService reports) { this.status = status; this.gst = gst; this.reports = reports; }

    @GetMapping("/status")
    @RequirePermission(FiGst.P_GST_READ)
    public Map<String, Object> status(@RequestParam("company") String company) { return status.status(CompanyScope.require(company)); }

    @GetMapping("/check")
    @RequirePermission(FiGst.P_GST_READ)
    public List<TaxService.Finding> check(@RequestParam("company") String company) { return status.findings(CompanyScope.require(company)); }

    @PostMapping("/determine")
    @RequirePermission(FiGst.P_GST_DETERMINE)
    public GstApi.Result determine(@RequestBody DetermineRequest r) {
        if (r == null || r.lines() == null || r.lines().isEmpty()) throw new PlatformException.BadRequest("At least one line is required.");
        LocalDate on;
        try { on = LocalDate.parse(r.date()); } catch (RuntimeException e) { throw new PlatformException.BadRequest("date must be yyyy-MM-dd."); }
        List<GstApi.LineIn> in = new ArrayList<>();
        int n = 0;
        for (Line l : r.lines()) { n++; if (l.base() == null) throw new PlatformException.BadRequest("Line " + n + ": base (minor units) is required."); in.add(new GstApi.LineIn(l.lineNo() == null ? n : l.lineNo(), l.itemKey(), l.hsn(), l.taxCode(), l.base())); }
        String dir = r.direction() == null ? "" : r.direction().trim().toUpperCase(java.util.Locale.ROOT);
        return gst.determine(new GstApi.Request(CompanyScope.require(r.companyCode()), dir, on, r.partner(), r.supplyType(), Boolean.TRUE.equals(r.reverseCharge()), r.placeOfSupply(), r.shipToState(), r.registration(), null, in));
    }

    @GetMapping("/itc")
    @RequirePermission(FiGst.P_GST_REPORT)
    public GstReportService.Itc itc(@RequestParam("company") String company, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.itc(CompanyScope.require(company), from, to);
    }

    @GetMapping("/itc/export")
    @RequirePermission(FiGst.P_GST_REPORT)
    public Map<String, Object> itcExport(@RequestParam("company") String company, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        var r = reports.itc(CompanyScope.require(company), from, to);
        return Data.mapOf("filename", "itc-workings-" + company + "-" + from + "-" + to + ".csv", "mediaType", "text/csv", "content", reports.itcCsv(r));
    }

    @GetMapping("/liability")
    @RequirePermission(FiGst.P_GST_REPORT)
    public GstReportService.Liability liability(@RequestParam("company") String company, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.liability(CompanyScope.require(company), from, to);
    }

    @GetMapping("/liability/export")
    @RequirePermission(FiGst.P_GST_REPORT)
    public Map<String, Object> liabilityExport(@RequestParam("company") String company, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        var r = reports.liability(CompanyScope.require(company), from, to);
        return Data.mapOf("filename", "tax-liability-" + company + "-" + from + "-" + to + ".csv", "mediaType", "text/csv", "content", reports.liabilityCsv(r));
    }
}
