package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.privacy.api.OpsDrillTypes;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyPermissions;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes;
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

/**
 * Consent records, data subject requests (module privacy) and the recovery drill log (module ops) through the document engine. The coarse gate is privacy.docs.access;
 * the engine enforces the permission of each kind and action, and the kind switches (privacy.consent.enabled, privacy.requests.enabled, ops.drill.enabled) close the kinds when off.
 */
@RestController
@RequestMapping("/api/privacy/docs")
public class PrivacyDocController {
    private final DocEngine engine;

    public PrivacyDocController(DocEngine engine) { this.engine = engine; }

    private static String module(String kind) {
        if (PrivacyTypes.CONSENT.equals(kind) || PrivacyTypes.REQUEST.equals(kind)) return PrivacyTypes.MODULE;
        if (OpsDrillTypes.DRILL.equals(kind)) return OpsDrillTypes.MODULE;
        throw new PlatformException.NotFound("There is no document type '" + kind + "' here.");
    }

    @GetMapping("/{kind}")
    @RequirePermission(PrivacyPermissions.DOCS_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list(module(kind), kind, RecordStore.Query.of(kind).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/{kind}/{number}")
    @RequirePermission(PrivacyPermissions.DOCS_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get(module(kind), kind, number, CurrentUser.require()); }

    @PostMapping("/{kind}")
    @RequirePermission(PrivacyPermissions.DOCS_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create(module(kind), kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/{kind}/{number}")
    @RequirePermission(PrivacyPermissions.DOCS_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update(module(kind), kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/{kind}/{number}/actions/{action}")
    @RequirePermission(PrivacyPermissions.DOCS_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition(module(kind), kind, number, action, body.params(), CurrentUser.require());
    }
}
