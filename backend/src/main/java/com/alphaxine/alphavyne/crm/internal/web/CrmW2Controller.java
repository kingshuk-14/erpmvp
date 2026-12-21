package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.crm.internal.service.CrmW2Service;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W2 CRM: consent opt-out and data-subject export and erasure, lead intake, replies from templates, ticket time billing and report. */
@RestController
@RequestMapping("/api/crm/w2")
public class CrmW2Controller {
    private final CrmW2Service svc;

    public CrmW2Controller(CrmW2Service svc) { this.svc = svc; }

    public record OptOutRequest(String email, String reason) {}
    public record EraseRequest(String email, String number, String reason) {}
    public record EmailLead(String from, String subject, String body, String form) {}
    public record ReplyRequest(String template, boolean internal) {}
    public record BillRequest(String company, String ticket, String customer) {}

    @PostMapping("/consent/opt-out")
    @RequirePermission(CrmW2.P_OPTOUT)
    public Map<String, Object> optOut(@RequestBody OptOutRequest r) { return svc.optOut(r.email(), r.reason(), CurrentUser.require()); }

    @GetMapping("/subject")
    @RequirePermission(CrmW2.P_SUBJECT_EXPORT)
    public Map<String, Object> export(@RequestParam(name = "email", required = false) String email, @RequestParam(name = "number", required = false) String number) { return svc.subjectExport(email, number, CurrentUser.require()); }

    @PostMapping("/subject/erase")
    @RequirePermission(CrmW2.P_SUBJECT_ERASE)
    public Map<String, Object> erase(@RequestBody EraseRequest r) { return svc.subjectErase(r.email(), r.number(), r.reason(), CurrentUser.require()); }

    @PostMapping("/leads/intake")
    @RequirePermission(CrmW2.P_INTAKE)
    public Map<String, Object> intake(@RequestBody CrmW2Service.Intake r) { return svc.intake(r, CurrentUser.require()); }

    @PostMapping("/leads/from-email")
    @RequirePermission(CrmW2.P_INTAKE)
    public Map<String, Object> fromEmail(@RequestBody EmailLead r) { return svc.fromEmail(r.from(), r.subject(), r.body(), r.form(), CurrentUser.require()); }

    @PostMapping("/tickets/{number}/reply")
    @RequirePermission(CrmW2.P_TEMPLATE_REPLY)
    public Doc reply(@PathVariable("number") String number, @RequestBody ReplyRequest r) { return svc.replyFromTemplate(number, r.template(), r.internal(), CurrentUser.require()); }

    @PostMapping("/ticket-time/bill")
    @RequirePermission(CrmW2.P_TIME_BILL)
    public List<CrmW2Service.BillResult> bill(@RequestBody BillRequest r) { return svc.bill(r.company() == null ? "1000" : r.company(), r.ticket(), r.customer(), CurrentUser.require()); }

    @GetMapping("/ticket-time/report")
    @RequirePermission(CrmW2.P_TIME_READ)
    public Map<String, Object> timeReport(@RequestParam(name = "ticket", required = false) String ticket, @RequestParam(name = "customer", required = false) String customer,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return svc.timeReport(ticket, customer, from, to);
    }

    public record FileBody(String name, String contentType, String base64) {}

    @org.springframework.web.bind.annotation.PostMapping("/files/{kind}/{number}")
    @RequirePermission(CrmW2.P_FILES)
    public Object upload(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody FileBody b) {
        byte[] bytes;
        try { bytes = java.util.Base64.getDecoder().decode(b.base64() == null ? "" : b.base64()); } catch (IllegalArgumentException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("The file content is not valid base64."); }
        return svc.attach(kind, number, b.name(), b.contentType(), bytes, CurrentUser.require().username());
    }

    @GetMapping("/files/{kind}/{number}")
    @RequirePermission(CrmW2.P_FILES_READ)
    public Object files(@PathVariable("kind") String kind, @PathVariable("number") String number) { return svc.filesOf(kind, number); }
}
