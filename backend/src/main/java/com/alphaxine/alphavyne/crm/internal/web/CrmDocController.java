package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmPermissions;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** CRM documents driven by the document engine. The coarse gate is the module access permission; the engine enforces the permission of each document type and action. */
@RestController
@RequestMapping("/api/crm/docs")
public class CrmDocController {
    private final DocEngine engine;

    public CrmDocController(DocEngine engine) { this.engine = engine; }

    @GetMapping("/{kind}")
    @RequirePermission(CrmPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "company", required = false) String company,
                          @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list("crm", kind, RecordStore.Query.of(kind).company(company).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/{kind}/{number}")
    @RequirePermission(CrmPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get("crm", kind, number, CurrentUser.require()); }

    @PostMapping("/{kind}")
    @RequirePermission(CrmPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create("crm", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/{kind}/{number}")
    @RequirePermission(CrmPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("crm", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/{kind}/{number}/actions/{action}")
    @RequirePermission(CrmPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("crm", kind, number, action, body.params(), CurrentUser.require());
    }
}
