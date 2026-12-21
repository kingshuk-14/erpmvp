package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.crm.internal.service.CrmB2Service;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 reads of CRM: win/loss, sales credit, ticket analysis, satisfaction and field history. */
@RestController
@RequestMapping("/api/crm/b2")
public class CrmB2Controller {
    private final CrmB2Service svc;

    public CrmB2Controller(CrmB2Service svc) { this.svc = svc; }

    @GetMapping("/winloss")
    @RequirePermission(CrmB2.P_WINLOSS_READ)
    public Map<String, Object> winLoss(@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.winLoss(from, to, CurrentUser.require()); }

    @GetMapping("/credit")
    @RequirePermission(CrmB2.P_CREDIT_READ)
    public Map<String, Object> credit(@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.salesCredit(from, to, CurrentUser.require()); }

    @GetMapping("/tickets/analysis")
    @RequirePermission(CrmB2.P_TICKET_ANALYSIS)
    public Map<String, Object> tickets(@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.ticketAnalysis(from, to, CurrentUser.require()); }

    @GetMapping("/csat")
    @RequirePermission(CrmB2.P_CSAT_READ)
    public Map<String, Object> csat(@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.csat(from, to, CurrentUser.require()); }

    @GetMapping("/history")
    @RequirePermission(CrmB2.P_HISTORY_READ)
    public Map<String, Object> history(@RequestParam("kind") String kind, @RequestParam("number") String number) { return svc.history(kind, number, CurrentUser.require()); }
}
