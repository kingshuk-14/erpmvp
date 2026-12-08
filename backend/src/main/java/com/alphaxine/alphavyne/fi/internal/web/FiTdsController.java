package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.TdsApi;
import com.alphaxine.alphavyne.fi.internal.service.TdsPayableService;
import com.alphaxine.alphavyne.fi.internal.service.TdsReceivableService;
import com.alphaxine.alphavyne.fi.internal.service.TdsService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * TDS (WP-02): status, configuration check, register, threshold counters, exceptions, the Form 26AS match view and a calculation preview. Everything here is read only: deductions are posted by
 * the cash application, a confirmation of a 26AS match or a write-off is a document transition with its own permission, and nothing is filed.
 */
@RestController
@RequestMapping("/api/finance/tds")
public class FiTdsController {
    public record PreviewLine(String ref, Long gross, Long tax, Boolean taxKnown) {}

    public record PreviewRequest(String companyCode, String party, String direction, String code, String date, List<PreviewLine> lines) {}

    private final TdsReceivableService receivable;
    private final TdsService tds;
    private final TdsPayableService payable;

    public FiTdsController(TdsReceivableService receivable, TdsService tds, TdsPayableService payable) {
        this.receivable = receivable;
        this.tds = tds;
        this.payable = payable;
    }

    /** Quarterly data for the return, one row per withholding entry. A plain data extract: not a return, not validated, no file layout claim. */
    @GetMapping("/payable/extract")
    @RequirePermission(FiTds.P_READ)
    public Map<String, Object> extract(@RequestParam("company") String company, @RequestParam("taxYear") String taxYear, @RequestParam(value = "quarter", required = false) String quarter) {
        String csv = payable.extractCsv(CompanyScope.require(company), taxYear, blank(quarter));
        String name = "tds-" + TdsPayableService.EXTRACT_LABEL.replace(' ', '-') + "-" + taxYear + (blank(quarter) == null ? "" : "-" + quarter) + ".csv";
        return Map.of("label", TdsPayableService.EXTRACT_LABEL, "fileName", name, "csv", csv);
    }

    /** Withholding not yet deposited for a section (code) and quarter. */
    @GetMapping("/payable/open")
    @RequirePermission(FiTds.P_READ)
    public Map<String, Object> open(@RequestParam("company") String company, @RequestParam("code") String code, @RequestParam("taxYear") String taxYear, @RequestParam("quarter") String quarter) {
        return Map.of("code", code, "taxYear", taxYear, "quarter", quarter, "openPayableMinor", payable.openPayable(CompanyScope.require(company), code, taxYear, quarter), "label", TdsPayableService.EXTRACT_LABEL);
    }

    @GetMapping("/status")
    @RequirePermission(FiTds.P_READ)
    public Map<String, Object> status(@RequestParam("company") String company) { return receivable.status(CompanyScope.require(company)); }

    @GetMapping("/check")
    @RequirePermission(FiTds.P_READ)
    public List<TdsReceivableService.Finding> check() { return receivable.check(); }

    @GetMapping("/register")
    @RequirePermission(FiTds.P_READ)
    public List<TdsReceivableService.RegisterRow> register(@RequestParam("company") String company, @RequestParam(value = "direction", required = false) String direction,
                                                           @RequestParam(value = "taxYear", required = false) String taxYear, @RequestParam(value = "party", required = false) String party,
                                                           @RequestParam(value = "status", required = false) String status) {
        return receivable.register(CompanyScope.require(company), blank(direction), blank(taxYear), blank(party), blank(status));
    }

    @GetMapping("/positions")
    @RequirePermission(FiTds.P_READ)
    public List<TdsApi.TdsPosition> positions(@RequestParam("company") String company, @RequestParam("taxYear") String taxYear, @RequestParam(value = "party", required = false) String party) {
        return tds.positions(CompanyScope.require(company), taxYear, blank(party));
    }

    @GetMapping("/exceptions")
    @RequirePermission(FiTds.P_READ)
    public List<Doc> exceptions(@RequestParam("company") String company) { return receivable.openExceptions(CompanyScope.require(company)); }

    @GetMapping("/26as/match")
    @RequirePermission(FiTds.P_READ)
    public List<TdsReceivableService.MatchRow> match(@RequestParam("company") String company, @RequestParam(value = "taxYear", required = false) String taxYear) {
        return receivable.matchView(CompanyScope.require(company), blank(taxYear));
    }

    /** A calculation from the signed rate table; does not lock or change the counter and posts nothing. */
    @PostMapping("/preview")
    @RequirePermission(FiTds.P_READ)
    public TdsApi.TdsComputation preview(@RequestBody PreviewRequest r) {
        if (r == null || r.lines() == null || r.lines().isEmpty()) throw new PlatformException.BadRequest("At least one line is required.");
        LocalDate on;
        try { on = LocalDate.parse(r.date()); } catch (RuntimeException e) { throw new PlatformException.BadRequest("date must be yyyy-MM-dd."); }
        List<TdsApi.Line> lines = r.lines().stream().map(l -> new TdsApi.Line(l.ref() == null ? "line" : l.ref(), l.gross() == null ? 0 : l.gross(), l.tax() == null ? 0 : l.tax(), l.taxKnown() == null || l.taxKnown())).toList();
        return tds.compute(new TdsApi.TdsRequest(CompanyScope.require(r.companyCode()), r.party(), r.direction(), blank(r.code()), on, lines));
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
