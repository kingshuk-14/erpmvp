package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.co.internal.service.CoAvailabilityService;
import com.alphaxine.alphavyne.co.internal.service.CoMultiYearService;
import com.alphaxine.alphavyne.co.internal.service.CoPaTargetService;
import com.alphaxine.alphavyne.co.internal.service.CoW1Output;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import org.springframework.web.bind.annotation.PathVariable;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Base64;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 1 Controlling reads: availability (plan, actual, commitment) per cost centre and order, CSV of it, and the variance report as PDF. Read only; company scope is checked on every call. */
@RestController
@RequestMapping("/api/co/w1")
public class CoW1Controller {
    private final CoAvailabilityService service;
    private final ConfigApi config;

    private final CoW1Output output;
    private final CoMultiYearService multiYear;
    private final CoPaTargetService paTargets;

    public CoW1Controller(CoAvailabilityService service, ConfigApi config, CoW1Output output, CoMultiYearService multiYear, CoPaTargetService paTargets) { this.service = service; this.config = config; this.output = output; this.multiYear = multiYear; this.paTargets = paTargets; }

    private static String company(String c) {
        Principal by = CurrentUser.require();
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, c)) throw new PlatformException.Forbidden("You have no access to company code " + c + ".");
        return c;
    }

    @GetMapping("/availability/cost-centres")
    @RequirePermission(CoW1.P_AVAILABILITY_READ)
    public Map<String, Object> costCentres(@RequestParam("company") String company, @RequestParam("year") int year, @RequestParam("plan") String plan, @RequestParam(name = "asOfMonth", defaultValue = "12") int asOfMonth,
                                           @RequestParam(name = "costCentre", required = false) String costCentre) {
        return service.costCentres(company(company), year, plan, asOfMonth, costCentre);
    }

    @GetMapping("/availability/cost-centres/export")
    @RequirePermission(CoW1.P_AVAILABILITY_READ)
    public Map<String, Object> costCentresCsv(@RequestParam("company") String company, @RequestParam("year") int year, @RequestParam("plan") String plan, @RequestParam(name = "asOfMonth", defaultValue = "12") int asOfMonth) {
        return Data.mapOf("filename", "availability-" + company + "-" + year + ".csv", "mediaType", "text/csv", "content", service.csv(service.costCentres(company(company), year, plan, asOfMonth, null)));
    }

    @GetMapping("/availability/orders")
    @RequirePermission(CoW1.P_AVAILABILITY_READ)
    public Map<String, Object> orders(@RequestParam("company") String company) { return service.orders(company(company)); }

    @GetMapping("/variance.pdf")
    @RequirePermission(CoW1.P_VARIANCE_PRINT)
    public Map<String, Object> variancePdf(@RequestParam("company") String company, @RequestParam("year") int year, @RequestParam("plan") String plan, @RequestParam(name = "costCentre", required = false) String costCentre) {
        byte[] b = service.variancePdf(company(company), year, plan, costCentre, config.string("fi.output.company_name", company), config.string("fi.output.footer", company));
        return Data.mapOf("filename", "variance-" + company + "-" + year + ".pdf", "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(b));
    }

    @GetMapping("/reconciliation/export")
    @RequirePermission(CoW1.P_RECON_EXPORT)
    public Map<String, Object> reconciliationCsv(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to) {
        java.time.LocalDate f, t;
        try { f = java.time.LocalDate.parse(from); t = java.time.LocalDate.parse(to); } catch (java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("Give the dates as YYYY-MM-DD."); }
        return Data.mapOf("filename", "fi-co-reconciliation-" + company + "-" + from + "-" + to + ".csv", "mediaType", "text/csv", "content", output.reconciliationCsv(company(company), f, t));
    }

    @GetMapping("/estimates/{number}/pdf")
    @RequirePermission(CoW1.P_ESTIMATE_PRINT)
    public Map<String, Object> estimatePdf(@PathVariable("number") String number) {
        Doc est = output.estimate(number);
        company(est.companyCode());
        byte[] b = output.estimatePdf(est, config.string("fi.output.company_name", est.companyCode()), config.string("fi.output.footer", est.companyCode()));
        return Data.mapOf("filename", number + ".pdf", "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(b));
    }

    @GetMapping("/multi-year")
    @RequirePermission(CoW1.P_MULTIYEAR_READ)
    public Map<String, Object> multiYear(@RequestParam("company") String company, @RequestParam("fromYear") int fromYear, @RequestParam("toYear") int toYear, @RequestParam(name = "kind", required = false) String kind,
                                         @RequestParam(name = "costCentre", required = false) String costCentre) {
        return multiYear.report(company(company), fromYear, toYear, kind, costCentre);
    }

    @GetMapping("/pa-targets")
    @RequirePermission(CoW1.P_PA_TARGET_READ)
    public Map<String, Object> paTargets(@RequestParam("company") String company, @RequestParam("year") int year, @RequestParam(name = "asOf", required = false) String asOf) {
        try { return paTargets.report(company(company), year, asOf == null || asOf.isBlank() ? null : java.time.LocalDate.parse(asOf)); }
        catch (java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }
}
