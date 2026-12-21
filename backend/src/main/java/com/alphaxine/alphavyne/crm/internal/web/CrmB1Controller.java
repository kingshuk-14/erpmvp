package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmB1;
import com.alphaxine.alphavyne.crm.internal.service.CrmB1Service;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B1 CRM reads: analytics, possible duplicates, due tasks. Read only; rows are those the caller may see. */
@RestController
@RequestMapping("/api/crm/b1")
public class CrmB1Controller {
    private final CrmB1Service service;
    private final com.alphaxine.alphavyne.crm.internal.service.CrmQuotePdfService quotes;

    public CrmB1Controller(CrmB1Service service, com.alphaxine.alphavyne.crm.internal.service.CrmQuotePdfService quotes) { this.service = service; this.quotes = quotes; }

    @GetMapping("/analytics")
    @RequirePermission(CrmB1.P_ANALYTICS_READ)
    public Map<String, Object> analytics(@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.analytics(from, to, CurrentUser.require());
    }

    @GetMapping("/duplicates")
    @RequirePermission(CrmB1.P_DUPLICATES_READ)
    public Map<String, Object> duplicates(@RequestParam(name = "kind", defaultValue = "LEAD") String kind) { return service.duplicates(kind, CurrentUser.require()); }

    @GetMapping("/tasks/due")
    @RequirePermission(CrmB1.P_TASKS_READ)
    public Map<String, Object> dueTasks(@RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf, @RequestParam(name = "owner", required = false) String owner) {
        return service.dueTasks(asOf, owner, CurrentUser.require());
    }

    @GetMapping("/quotes/{number}/quote.pdf")
    @RequirePermission(CrmB1.P_QUOTE_PRINT)
    public Map<String, Object> quotation(@org.springframework.web.bind.annotation.PathVariable("number") String number, @RequestParam(name = "company", defaultValue = "1000") String company) {
        byte[] pdf = quotes.pdf(number, company, CurrentUser.require());
        return com.alphaxine.alphavyne.platform.common.records.Data.mapOf("number", number, "filename", "quote-" + number + ".pdf", "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(pdf));
    }
}
