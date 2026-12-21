package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.service.PostingControlService;
import com.alphaxine.alphavyne.fi.internal.service.ReversalService;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B1 Finance reads. Read-only. */
@RestController
@RequestMapping("/api/finance/b1")
public class FiB1Controller {
    private final PostingControlService controls;
    private final ReversalService reversals;
    private final com.alphaxine.alphavyne.fi.internal.service.EntryChangeHook changes;
    private final com.alphaxine.alphavyne.fi.internal.service.CollectionsService collections;
    private final com.alphaxine.alphavyne.fi.internal.service.FiOutputService output;
    private final com.alphaxine.alphavyne.platform.records.api.DocEngine engine;
    private final com.alphaxine.alphavyne.fi.internal.service.JournalRequestService journals;

    public FiB1Controller(PostingControlService controls, ReversalService reversals, com.alphaxine.alphavyne.fi.internal.service.JournalRequestService journals,
                           com.alphaxine.alphavyne.fi.internal.service.EntryChangeHook changes,
                           com.alphaxine.alphavyne.fi.internal.service.CollectionsService collections, com.alphaxine.alphavyne.fi.internal.service.FiOutputService output, com.alphaxine.alphavyne.platform.records.api.DocEngine engine) {
        this.output = output; this.engine = engine; this.collections = collections; this.changes = changes; this.controls = controls; this.reversals = reversals; this.journals = journals;
    }

    /** Mass reversal (FI-028): explicit entries or a selection; {@code dryRun} lists what would be reversed. One result row per entry. */
    @PostMapping("/entries/reverse-mass")
    @RequirePermission(FiPermissions.JOURNAL_REVERSE)
    public ReversalService.MassResult reverseMass(@RequestBody ReversalService.MassRequest req) {
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(req.company());
        journals.assertDirectPostingAllowed(req.company());
        return reversals.mass(req, CurrentUser.username());
    }

    /** The text and reference of an entry as they read now (original plus applied changes) and the log of changes (FI-029). */
    @GetMapping("/entries/{number}/changes")
    @RequirePermission(FiPermissions.JOURNAL_READ)
    public Map<String, Object> entryChanges(@org.springframework.web.bind.annotation.PathVariable("number") String number, @RequestParam("company") String company) {
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(company);
        return changes.effective(company, number);
    }

    private static Map<String, Object> pdf(String filename, byte[] bytes) {
        return com.alphaxine.alphavyne.platform.common.records.Data.mapOf("filename", filename, "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(bytes));
    }

    /** Customer statement as PDF (FI-084). */
    @GetMapping("/output/statement.pdf")
    @RequirePermission(FiB1.P_OUTPUT_PRINT)
    public Map<String, Object> statementPdf(@RequestParam("company") String company, @RequestParam("customer") String customer,
            @RequestParam(name = "from", required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
            @RequestParam("to") @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to) {
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(company);
        return pdf("statement-" + customer + ".pdf", output.statementPdf(company, customer, from, to));
    }

    /** One customer's notice of a dunning run as PDF (FI-083). */
    @GetMapping("/output/dunning/{run}/notice.pdf")
    @RequirePermission(FiB1.P_OUTPUT_PRINT)
    public Map<String, Object> dunningPdf(@org.springframework.web.bind.annotation.PathVariable("run") String run, @RequestParam("customer") String customer) {
        var d = engine.get("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.DUNNINGRUN, run, CurrentUser.require());
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(d.companyCode());
        return pdf("dunning-" + run + "-" + customer + ".pdf", output.dunningPdf(d, customer));
    }

    /** Journal voucher as PDF (FI-151). */
    @GetMapping("/output/voucher.pdf")
    @RequirePermission(FiB1.P_OUTPUT_PRINT)
    public Map<String, Object> voucherPdf(@RequestParam("company") String company, @RequestParam("number") String number) {
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(company);
        return pdf("voucher-" + number.replace('/', '-') + ".pdf", output.voucherPdf(company, number));
    }

    /** Income statement and balance sheet as PDF (FI-152). */
    @GetMapping("/output/financial-statements.pdf")
    @RequirePermission(FiB1.P_OUTPUT_PRINT)
    public Map<String, Object> statementsPdf(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") com.alphaxine.alphavyne.fi.internal.domain.Ledger framework,
            @RequestParam("from") @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
            @RequestParam("to") @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to) {
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(company);
        return pdf("financial-statements-" + company + ".pdf", output.financialStatementsPdf(company, framework, from, to));
    }

    public record EmailRequest(String company, String kind, String customer, String run, java.time.LocalDate from, java.time.LocalDate to, List<String> recipients, String subject, String body, boolean resend) {}

    /** E-mail a customer statement (kind STATEMENT) or a dunning notice (kind DUNNING) as PDF (FI-083, FI-084); the mail delivery log keeps the result. */
    @PostMapping("/output/email")
    @RequirePermission(FiB1.P_OUTPUT_EMAIL)
    public com.alphaxine.alphavyne.platform.mail.api.MailResult email(@RequestBody EmailRequest req) {
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(req.company());
        boolean dunning = "DUNNING".equals(req.kind());
        if (!dunning && !"STATEMENT".equals(req.kind())) throw new PlatformException.BadRequest("kind must be STATEMENT or DUNNING");
        byte[] bytes;
        String relatedKind, relatedNumber, file;
        if (dunning) {
            var d = engine.get("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.DUNNINGRUN, req.run(), CurrentUser.require());
            com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(d.companyCode());
            bytes = output.dunningPdf(d, req.customer()); relatedKind = "DUNNINGRUN"; relatedNumber = req.run(); file = "dunning-" + req.run() + "-" + req.customer() + ".pdf";
        } else {
            bytes = output.statementPdf(req.company(), req.customer(), req.from(), req.to()); relatedKind = "CUSTOMER"; relatedNumber = req.customer(); file = "statement-" + req.customer() + ".pdf";
        }
        return output.email(req.company(), req.recipients(), req.subject(), req.body(), relatedKind, relatedNumber, file, bytes, req.resend(), CurrentUser.require());
    }

    /** The collector worklist (FI-087). */
    @GetMapping("/collections/worklist")
    @RequirePermission(FiB1.P_COLLECTIONS_READ)
    public Map<String, Object> worklist(@RequestParam("company") String company, @RequestParam("asOf") @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate asOf,
            @RequestParam(name = "owner", required = false) String owner) {
        com.alphaxine.alphavyne.fi.internal.web.CompanyScope.require(company);
        return collections.worklist(company, asOf, owner);
    }

    /** The posting controls in force for a company code: the switches and the records they read. */
    @GetMapping("/posting-controls")
    @RequirePermission(FiB1.P_POSTING_CONTROL_READ)
    public Map<String, Object> postingControls(@RequestParam("company") String company) {
        if (company == null || company.isBlank()) throw new PlatformException.BadRequest("company is required");
        return controls.overview(company);
    }
}
