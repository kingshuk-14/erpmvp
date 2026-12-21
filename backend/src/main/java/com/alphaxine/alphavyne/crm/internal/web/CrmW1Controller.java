package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.crm.internal.service.CrmW1Service;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W1 reads of CRM: knowledge base search and ticket suggestions, accounts of a contact and contacts of an account, territories, NPS. */
@RestController
@RequestMapping("/api/crm/w1")
public class CrmW1Controller {
    private final CrmW1Service svc;

    private final com.alphaxine.alphavyne.crm.internal.service.CrmQuoteMailService quoteMail;

    public CrmW1Controller(CrmW1Service svc, com.alphaxine.alphavyne.crm.internal.service.CrmQuoteMailService quoteMail) { this.svc = svc; this.quoteMail = quoteMail; }

    @org.springframework.web.bind.annotation.PostMapping("/quotes/{number}/email")
    @RequirePermission(CrmW1.P_QUOTE_MAIL)
    public com.alphaxine.alphavyne.crm.internal.service.CrmQuoteMailService.SendResult emailQuote(@PathVariable("number") String number, @RequestParam(name = "company", defaultValue = "1000") String company, @RequestParam(name = "to", required = false) String to) {
        return quoteMail.send(number, company, to, CurrentUser.require());
    }

    @GetMapping("/kb/search")
    @RequirePermission(CrmW1.P_KB_SEARCH)
    public List<Map<String, Object>> search(@RequestParam("q") String q, @RequestParam(value = "limit", defaultValue = "10") int limit) { return svc.search(q, limit, CurrentUser.require()); }

    @GetMapping("/tickets/{number}/suggestions")
    @RequirePermission(CrmW1.P_KB_SEARCH)
    public Map<String, Object> suggestions(@PathVariable("number") String number) { return svc.suggestions(number, CurrentUser.require()); }

    @GetMapping("/contacts/{number}/accounts")
    @RequirePermission("crm.contact.read")
    public Map<String, Object> contactAccounts(@PathVariable("number") String number) { return svc.contactAccounts(number, CurrentUser.require()); }

    @GetMapping("/accounts/{customer}/contacts")
    @RequirePermission("crm.contact.read")
    public Map<String, Object> accountContacts(@PathVariable("customer") String customer) { return svc.accountContacts(customer, CurrentUser.require()); }

    @GetMapping("/territories/report")
    @RequirePermission(CrmW1.P_TERRITORY_REPORT)
    public Map<String, Object> territories() { return svc.territoryReport(CurrentUser.require()); }

    @GetMapping("/nps")
    @RequirePermission("crm.csatreport.read")
    public Map<String, Object> nps(@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.nps(from, to, CurrentUser.require()); }
}
