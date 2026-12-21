package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.internal.service.FiArW2Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 2 receivables: interest on overdue items (FI-088), computation and draft invoices. */
@RestController
@RequestMapping("/api/finance/w2/ar")
public class FiArW2Controller {
    private final FiArW2Service service;
    private final DocEngine engine;
    private final com.alphaxine.alphavyne.fi.internal.service.FiGrIrService grir;

    public FiArW2Controller(FiArW2Service service, DocEngine engine, com.alphaxine.alphavyne.fi.internal.service.FiGrIrService grir) { this.service = service; this.engine = engine; this.grir = grir; }

    @GetMapping("/grir-clearing")
    @RequirePermission(FiW2.P_GRIR_READ)
    public Map<String, Object> grirProposal(@RequestParam("company") String company, @RequestParam("asOf") String asOf) { CompanyScope.require(company); return grir.proposal(company, date(asOf)); }

    /** Body: company, asOf. Posts the clearing journal (needs fi.grir.clearing_enabled and both accounts). */
    @PostMapping("/grir-clearing/post")
    @RequirePermission(FiW2.P_GRIR_POST)
    public Map<String, Object> grirPost(@RequestBody Map<String, Object> body) {
        String company = Data.str(body, "company");
        CompanyScope.require(company);
        return Data.mapOf("journal", grir.post(company, date(Data.str(body, "asOf")), CurrentUser.username()));
    }

    private static LocalDate date(String s) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Give the as-of date as YYYY-MM-DD."); }
    }

    @GetMapping("/overdue-interest")
    @RequirePermission(FiW2.P_OVERDUE_INTEREST)
    public Map<String, Object> overdueInterest(@RequestParam("company") String company, @RequestParam("asOf") String asOf, @RequestParam(name = "customer", required = false) String customer) {
        CompanyScope.require(company);
        return service.overdueInterest(company, date(asOf), customer);
    }

    @GetMapping("/ecl")
    @RequirePermission(FiW2.P_ECL_READ)
    public Map<String, Object> ecl(@RequestParam("company") String company, @RequestParam("asOf") String asOf) { CompanyScope.require(company); return service.ecl(company, date(asOf)); }

    /** Body: company, asOf. Posts the true-up journal of the loss allowance (needs fi.ecl.enabled and both accounts). */
    @PostMapping("/ecl/post")
    @RequirePermission(FiW2.P_ECL_POST)
    public Map<String, Object> eclPost(@RequestBody Map<String, Object> body) {
        String company = Data.str(body, "company");
        CompanyScope.require(company);
        return Data.mapOf("journal", service.postEcl(company, date(Data.str(body, "asOf")), CurrentUser.username()));
    }

    /** Body: company, asOf, category, customer (optional). Creates draft customer invoices; nothing is posted. */
    @PostMapping("/overdue-interest/invoices")
    @RequirePermission(FiW2.P_OVERDUE_INTEREST_INVOICE)
    public Map<String, Object> invoices(@RequestBody Map<String, Object> body) {
        String company = Data.str(body, "company");
        CompanyScope.require(company);
        List<String> created = service.createInterestInvoices(company, date(Data.str(body, "asOf")), Data.str(body, "customer"), Data.str(body, "category"), engine, CurrentUser.require());
        return Data.mapOf("created", created);
    }
}
