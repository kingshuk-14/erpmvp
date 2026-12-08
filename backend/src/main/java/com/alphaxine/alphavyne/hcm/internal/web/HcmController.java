package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.internal.service.PeopleService;
import com.alphaxine.alphavyne.hcm.internal.service.ScopeService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/hcm")
public class HcmController {
    private final DocEngine engine;
    private final PeopleService people;
    private final ScopeService scope;

    private final com.alphaxine.alphavyne.hcm.internal.service.SelfService self;

    public HcmController(DocEngine engine, PeopleService people, ScopeService scope, com.alphaxine.alphavyne.hcm.internal.service.SelfService self) { this.engine = engine; this.people = people; this.scope = scope; this.self = self; }

    @GetMapping("/docs/{kind}")
    @RequirePermission(HcmPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        Principal by = CurrentUser.require();
        return engine.list("hcm", kind, RecordStore.Query.of(kind).company(company).status(status).text(q), by).stream().filter(d -> scope.visible(by, d)).map(d -> scope.redact(by, d)).toList();
    }

    @GetMapping("/docs/{kind}/{number}")
    @RequirePermission(HcmPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) {
        Principal by = CurrentUser.require();
        Doc d = engine.get("hcm", kind, number, by);
        if (!scope.visible(by, d)) throw new PlatformException.Forbidden("You can see your own records and those of the people who report to you.");
        return scope.redact(by, d);
    }

    @PostMapping("/docs/{kind}")
    @RequirePermission(HcmPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create("hcm", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/docs/{kind}/{number}")
    @RequirePermission(HcmPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("hcm", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/docs/{kind}/{number}/actions/{action}")
    @RequirePermission(HcmPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("hcm", kind, number, action, body.params(), CurrentUser.require());
    }

    @GetMapping("/org-chart")
    @RequirePermission(HcmPermissions.ORGCHART_READ)
    public Map<String, Object> orgChart(@RequestParam("company") String company) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        return people.orgChart(company);
    }

    @GetMapping("/leave-calendar")
    @RequirePermission(HcmPermissions.SELF_READ)
    public Map<String, Object> leaveCalendar(@RequestParam("from") String from, @RequestParam("to") String to) {
        return self.leaveCalendar(CurrentUser.require(), LocalDate.parse(from), LocalDate.parse(to));
    }

    @GetMapping("/leave-balance")
    @RequirePermission(HcmPermissions.BALANCE_READ)
    public Map<String, Object> balance(@RequestParam("employee") String employee, @RequestParam(name = "year", required = false) Integer year, @RequestParam(name = "statutory", required = false) Boolean statutory) {
        Principal by = CurrentUser.require();
        engine.get("hcm", "EMPLOYEE", employee, by);   // company scope and read permission of the employee record apply
        if (!scope.canSeeEmployee(by, employee)) throw new PlatformException.Forbidden("You can see your own leave balance and those of the people who report to you.");
        return people.leaveBalance(employee, year == null ? LocalDate.now().getYear() : year, Boolean.TRUE.equals(statutory));
    }
}
