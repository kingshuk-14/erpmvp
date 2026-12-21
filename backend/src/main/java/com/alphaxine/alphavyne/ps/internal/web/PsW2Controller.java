package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW2;
import com.alphaxine.alphavyne.ps.internal.service.PsW2Service;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 2 Project System reads. Each project report goes through the document engine first so company scope and project access apply. */
@RestController
@RequestMapping("/api/ps/w2")
public class PsW2Controller {
    private final DocEngine engine;
    private final PsW2Service service;

    public PsW2Controller(DocEngine engine, PsW2Service service) { this.engine = engine; this.service = service; }

    private Doc project(String number) { return engine.get("ps", PsDocTypes.PROJECT, number, CurrentUser.require()); }

    static LocalDate date(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }

    @GetMapping("/projects/{number}/assignments")
    @RequirePermission(PsW2.P_ASSIGNMENT_REPORT)
    public Map<String, Object> assignments(@PathVariable("number") String number, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) { project(number); return service.assignments(number, date(from), date(to)); }

    @GetMapping("/assignments/over-allocated")
    @RequirePermission(PsW2.P_ASSIGNMENT_REPORT)
    public Map<String, Object> overAllocated(@RequestParam("from") String from, @RequestParam("to") String to) { return service.overAllocated(date(from), date(to)); }

    @GetMapping("/projects/{number}/contract-link")
    @RequirePermission(PsW2.P_CONTRACT_LINK)
    public Map<String, Object> contractLink(@PathVariable("number") String number) { project(number); return service.contractLink(number); }

    @GetMapping("/order-backlog")
    @RequirePermission(PsW2.P_ORDER_BACKLOG)
    public Map<String, Object> orderBacklog(@RequestParam("company") String company) {
        com.alphaxine.alphavyne.platform.security.Principal by = CurrentUser.require();
        if (!by.canAccess(com.alphaxine.alphavyne.platform.security.Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        return service.orderBacklog(company, p -> { try { engine.get("ps", PsDocTypes.PROJECT, p.number(), by); return true; } catch (RuntimeException e) { return false; } });
    }

    @GetMapping("/projects/{number}/documents")
    @RequirePermission(PsW2.P_WBS_DOCS)
    public Map<String, Object> documents(@PathVariable("number") String number) { project(number); return service.wbsDocuments(number); }

    @GetMapping("/networks/{number}/cost-plan")
    @RequirePermission(PsW2.P_NETWORK_COST)
    public Map<String, Object> networkCost(@PathVariable("number") String number) { engine.get("ps", PsDocTypes.NETWORK, number, CurrentUser.require()); return service.networkCost(number); }

    @GetMapping("/projects/{number}/material-requirements")
    @RequirePermission(PsW2.P_MATERIAL_REQ)
    public Map<String, Object> materialRequirements(@PathVariable("number") String number) { project(number); return service.materialRequirements(number); }

    @GetMapping("/projects/{number}/rebillable-expenses")
    @RequirePermission(PsW2.P_REBILLABLE)
    public Map<String, Object> rebillable(@PathVariable("number") String number) { project(number); return service.rebillableExpenses(number); }

    @GetMapping("/projects/{number}/interest")
    @RequirePermission(PsW2.P_INTEREST)
    public Map<String, Object> interest(@PathVariable("number") String number, @RequestParam("from") String from, @RequestParam("to") String to) { project(number); return service.interest(number, date(from), date(to)); }
}
