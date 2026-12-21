package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcW2;
import com.alphaxine.alphavyne.src.internal.service.SrcW2Service;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W2 Sourcing: guided requests and the bid security report. */
@RestController
@RequestMapping("/api/src/w2")
public class SrcW2Controller {
    private final SrcW2Service svc;

    public SrcW2Controller(SrcW2Service svc) { this.svc = svc; }

    @PostMapping("/guided/requests")
    @RequirePermission(SrcW2.P_GUIDED)
    public Map<String, Object> guided(@RequestBody SrcW2Service.GuidedRequest body) { return svc.guided(body, CurrentUser.require()); }

    @GetMapping("/portal/payments")
    @RequirePermission(SrcW2.P_PORTAL_PAYMENTS)
    public Map<String, Object> payments() { return svc.myPayments(CurrentUser.require()); }

    public record AnswerBody(java.util.List<Map<String, Object>> answers) {}

    @GetMapping("/registrations/{number}/questionnaire")
    @RequirePermission(SrcW2.P_REG_ANSWER)
    public Map<String, Object> regQuestionnaire(@org.springframework.web.bind.annotation.PathVariable("number") String number) { return svc.registrationQuestionnaire(number); }

    @PostMapping("/registrations/{number}/questionnaire")
    @RequirePermission(SrcW2.P_REG_ANSWER)
    public Object regAnswer(@org.springframework.web.bind.annotation.PathVariable("number") String number, @RequestBody AnswerBody body) { return svc.answerRegistration(number, body.answers(), CurrentUser.require()); }

    public record InvoiceBody(String invoiceNumber, String invoiceDate, String docKind, String creditFor, String note, java.util.List<Map<String, Object>> lines) {}

    @PostMapping("/portal/orders/{po}/invoices")
    @RequirePermission(com.alphaxine.alphavyne.src.api.SrcPermissions.PORTAL_INVOICE)
    public Object invoice(@org.springframework.web.bind.annotation.PathVariable("po") String po, @RequestBody InvoiceBody b) { return svc.submitInvoice(CurrentUser.require(), po, b.invoiceNumber(), b.invoiceDate(), b.docKind(), b.creditFor(), b.note(), b.lines()); }

    public record FileBody(String name, String contentType, String base64) {}

    @PostMapping("/files/{kind}/{number}")
    @RequirePermission(SrcW2.P_FILES)
    public Object upload(@org.springframework.web.bind.annotation.PathVariable("kind") String kind, @org.springframework.web.bind.annotation.PathVariable("number") String number, @RequestBody FileBody b) {
        byte[] bytes;
        try { bytes = java.util.Base64.getDecoder().decode(b.base64() == null ? "" : b.base64()); } catch (IllegalArgumentException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("The file content is not valid base64."); }
        return svc.attach(kind, number, b.name(), b.contentType(), bytes, CurrentUser.require());
    }

    @GetMapping("/files/{kind}/{number}")
    @RequirePermission(SrcW2.P_FILES_READ)
    public Object files(@org.springframework.web.bind.annotation.PathVariable("kind") String kind, @org.springframework.web.bind.annotation.PathVariable("number") String number) { return svc.filesOf(kind, number); }

    public record InviteBody(String email, String name) {}

    @PostMapping("/events/{number}/invite-email")
    @RequirePermission(SrcW2.P_INVITE_EMAIL)
    public Map<String, Object> inviteEmail(@org.springframework.web.bind.annotation.PathVariable("number") String number, @RequestBody InviteBody b) { return svc.inviteByEmail(number, b.email(), b.name(), CurrentUser.require()); }

    @GetMapping("/bid-securities/due")
    @RequirePermission(SrcW2.P_SECURITY_REPORT)
    public Map<String, Object> due(@RequestParam(value = "days", defaultValue = "0") int days) { return svc.securityDue(days); }
}
