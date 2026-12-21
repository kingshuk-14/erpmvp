package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.co.internal.service.CoPaService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave W3 Controlling: profitability analysis by operating concern. Company scope is checked on every call. */
@RestController
@RequestMapping("/api/co/w3")
public class CoW3Controller {
    private final CoPaService pa;
    private final com.alphaxine.alphavyne.co.internal.service.CoIcService ic;
    private final com.alphaxine.alphavyne.co.internal.service.CoOverheadService overhead;
    private final com.alphaxine.alphavyne.co.internal.service.CoPayrollService payroll;
    private final com.alphaxine.alphavyne.co.internal.service.CoWipService wip;
    private final com.alphaxine.alphavyne.co.internal.service.CoPriceChangeService priceChange;
    private final com.alphaxine.alphavyne.co.internal.service.CoHierarchyCopyService hierCopy;

    public CoW3Controller(CoPaService pa, com.alphaxine.alphavyne.co.internal.service.CoIcService ic, com.alphaxine.alphavyne.co.internal.service.CoOverheadService overhead, com.alphaxine.alphavyne.co.internal.service.CoPayrollService payroll, com.alphaxine.alphavyne.co.internal.service.CoWipService wip, com.alphaxine.alphavyne.co.internal.service.CoPriceChangeService priceChange, com.alphaxine.alphavyne.co.internal.service.CoHierarchyCopyService hierCopy) { this.hierCopy = hierCopy; this.priceChange = priceChange; this.wip = wip; this.payroll = payroll; this.pa = pa; this.ic = ic; this.overhead = overhead; }

    static String company(String c) {
        Principal by = CurrentUser.require();
        if (c != null && !c.isBlank() && !by.canAccess(Principal.SCOPE_COMPANY_CODE, c)) throw new PlatformException.Forbidden("You have no access to company code " + c + ".");
        return c == null || c.isBlank() ? null : c;
    }

    static LocalDate date(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }

    private static Map<String, Object> csv(String name, String content) { return Data.mapOf("filename", name, "mediaType", "text/csv", "content", content); }

    @GetMapping("/pa/report")
    @RequirePermission(CoPa.P_READ)
    public Map<String, Object> paReport(@RequestParam("concern") String concern, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "rows", required = false) String rows, @RequestParam(name = "cols", required = false) String cols,
                                        @RequestParam(name = "filter", required = false) String filter, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return pa.report(concern, company(company), rows, cols, filter, date(from), date(to));
    }

    @GetMapping("/pa/report/export")
    @RequirePermission(CoPa.P_READ)
    public Map<String, Object> paReportCsv(@RequestParam("concern") String concern, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "rows", required = false) String rows, @RequestParam(name = "filter", required = false) String filter,
                                           @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return csv("profitability-" + concern + ".csv", pa.reportCsv(pa.report(concern, company(company), rows, null, filter, date(from), date(to))));
    }

    /** Body: concern, company, from, to. */
    @PostMapping("/pa/transfer")
    @RequirePermission(CoPa.P_TRANSFER)
    public Map<String, Object> paTransfer(@RequestBody Map<String, Object> body) {
        return pa.transfer(Data.str(body, "concern"), company(Data.str(body, "company")), date(Data.str(body, "from")), date(Data.str(body, "to")), CurrentUser.require().username());
    }

    /** The cost the provider cost centre of an agreement collected in a period: the usual cost base of a recharge. */
    @GetMapping("/ic/proposal")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoIc.P_PROPOSAL)
    public Map<String, Object> icProposal(@RequestParam("agreement") String agreement, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        Map<String, Object> r = ic.proposal(agreement, date(from), date(to));
        company(Data.str(r, "providerCompany")); company(Data.str(r, "receiverCompany"));
        return r;
    }

    /** What the overhead rules would charge on orders or cost centres up to a date (read only). */
    @GetMapping("/overhead/preview")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoOverhead.P_READ)
    public Map<String, Object> overheadPreview(@RequestParam("company") String company, @RequestParam("objectType") String objectType, @RequestParam(name = "object", required = false) String object, @RequestParam(name = "to", required = false) String to) {
        if (!"ORDER".equals(objectType) && !"COST_CENTRE".equals(objectType)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Object type is ORDER or COST_CENTRE (project overhead is read on the project).");
        return overhead.calculate(company(company), objectType, object, date(to));
    }

    /** What a posted payroll run would transfer to cost centres, and every line that cannot be placed (read only). */
    @GetMapping("/payroll-cost/preview")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoPayroll.P_READ)
    public Map<String, Object> payrollPreview(@RequestParam("company") String company, @RequestParam("payRun") String payRun) {
        return payroll.preview(company(company), payRun);
    }

    /** The work in progress of internal orders at a date and the change since the previous posted run (read only). */
    @GetMapping("/wip/preview")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoWip.P_READ)
    public Map<String, Object> wipPreview(@RequestParam("company") String company, @RequestParam(name = "asOf", required = false) String asOf) {
        LocalDate at = date(asOf);
        return wip.calculate(company(company), at == null ? LocalDate.now() : at);
    }

    /** The standard price changes that existing stock needs (released estimate against the stock price), read only. */
    @GetMapping("/price-change/preview")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoPriceChange.P_READ)
    public Map<String, Object> priceChangePreview(@RequestParam("company") String company, @RequestParam("plant") String plant, @RequestParam(name = "asOf", required = false) String asOf) {
        LocalDate at = date(asOf);
        return priceChange.preview(company(company), plant, at == null ? LocalDate.now() : at);
    }

    @org.springframework.web.bind.annotation.PostMapping("/hierarchies/{number}/copy")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoW3.P_HIER_COPY)
    public Map<String, Object> hierarchyCopy(@org.springframework.web.bind.annotation.PathVariable("number") String number, @org.springframework.web.bind.annotation.RequestBody Map<String, Object> body) {
        var d = hierCopy.copy(number, Data.str(body, "name"), CurrentUser.require().username());
        return Data.mapOf("hierarchy", d.number(), "copiedFrom", number);
    }

    @org.springframework.web.bind.annotation.PostMapping("/hierarchies/{number}/mass-change")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoW3.P_HIER_MASS)
    public Map<String, Object> hierarchyMassChange(@org.springframework.web.bind.annotation.PathVariable("number") String number, @org.springframework.web.bind.annotation.RequestBody Map<String, Object> body) {
        return hierCopy.massChange(number, Data.str(body, "memberFrom"), Data.str(body, "memberTo"), Data.str(body, "parentFrom"), Data.str(body, "parentTo"), CurrentUser.require().username());
    }

    /** A cost estimate split into cost components, with the PRODUCT overhead rules applied (read only). */
    @GetMapping("/estimates/{number}/components")
    @RequirePermission(com.alphaxine.alphavyne.co.api.CoOverhead.P_COMPONENTS)
    public Map<String, Object> estimateComponents(@org.springframework.web.bind.annotation.PathVariable("number") String number, @RequestParam(name = "on", required = false) String on) {
        Map<String, Object> r = overhead.components(number, date(on));
        company(Data.str(r, "company"));
        return r;
    }
}
