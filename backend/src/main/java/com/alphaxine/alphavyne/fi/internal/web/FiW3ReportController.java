package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW3Report;
import com.alphaxine.alphavyne.fi.internal.service.FiDisclosureService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 3 Finance, statutory reporting extracts and the archive manifest (FI-134, 165, 166, 147). */
@RestController
@RequestMapping("/api/finance/w3/disclosure")
public class FiW3ReportController {
    private final FiDisclosureService svc;
    private final com.alphaxine.alphavyne.fi.internal.service.FiMailService mail;

    public FiW3ReportController(FiDisclosureService svc, com.alphaxine.alphavyne.fi.internal.service.FiMailService mail) { this.svc = svc; this.mail = mail; }

    private static java.time.LocalDate d(String s) {
        if (s == null || s.isBlank()) throw new PlatformException.Invalid("A date is needed (YYYY-MM-DD).");
        return FiW3AssetController.date(s);
    }

    @GetMapping("/register")
    @RequirePermission(FiW3Report.P_REGISTER)
    public Map<String, Object> register(@RequestParam("company") String company, @RequestParam("register") String register, @RequestParam("from") String from, @RequestParam("to") String to) {
        CompanyScope.require(company); return svc.register(company, register, d(from), d(to));
    }

    @GetMapping("/equity-statement")
    @RequirePermission(FiW3Report.P_EQUITY)
    public Map<String, Object> equity(@RequestParam("company") String company, @RequestParam("fiscalYear") int fiscalYear) { CompanyScope.require(company); return svc.equityStatement(company, fiscalYear); }

    @PostMapping("/archive/manifest")
    @RequirePermission(FiW3Report.P_ARCHIVE_CREATE)
    public Doc manifest(@RequestBody Map<String, Object> body) { String c = Data.str(body, "company"); CompanyScope.require(c); return svc.createManifest(c, (int) Data.lng(body, "fiscalYear"), CurrentUser.require()); }

    @GetMapping("/archive/verify")
    @RequirePermission(FiW3Report.P_ARCHIVE_VERIFY)
    public Map<String, Object> verify(@RequestParam("company") String company, @RequestParam("fiscalYear") int fiscalYear) { CompanyScope.require(company); return svc.verifyManifest(company, fiscalYear); }

    @PostMapping("/mail")
    @RequirePermission(FiW3Report.P_MAIL_SEND)
    public Map<String, Object> sendMail(@RequestBody Map<String, Object> body) {
        String kind = Data.str(body, "kind"), number = Data.str(body, "number");
        CompanyScope.require(svc.companyOf(kind, number));
        return mail.send(kind, number, Data.str(body, "template"), Data.str(body, "to"), CurrentUser.require());
    }
}
