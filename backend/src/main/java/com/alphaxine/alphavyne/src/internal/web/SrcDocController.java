package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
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

/** SRC documents driven by the document engine. The coarse gate is the module access permission; the engine enforces the permission of each document type and action. */
@RestController
@RequestMapping("/api/src/docs")
public class SrcDocController {
    private final DocEngine engine;

    private final SrcKit kit;

    public SrcDocController(DocEngine engine, SrcKit kit) {
        this.engine = engine;
        this.kit = kit;
    }

    /** Auctions move with the clock: bring one up to date before it is read or acted on (a refresh inside an engine transition would clash with the engine's own update). */
    private void tick(String kind, String number) { if (SrcDocTypes.AUCTION.equals(kind) && number != null) kit.auctions().refresh(number); }

    @GetMapping("/{kind}")
    @RequirePermission(SrcPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "company", required = false) String company,
                          @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        if (SrcDocTypes.AUCTION.equals(kind)) for (Doc a : kit.core().all(kind)) kit.auctions().refresh(a.number());
        return engine.list("src", kind, RecordStore.Query.of(kind).company(company).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/{kind}/{number}")
    @RequirePermission(SrcPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { tick(kind, number); return engine.get("src", kind, number, CurrentUser.require()); }

    @PostMapping("/{kind}")
    @RequirePermission(SrcPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) {
        return engine.create("src", kind, body.header(), body.lines(), CurrentUser.require());
    }

    @PutMapping("/{kind}/{number}")
    @RequirePermission(SrcPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("src", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/{kind}/{number}/actions/{action}")
    @RequirePermission(SrcPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action,
                      @RequestBody DocRequests.Action body) {
        tick(kind, number);
        return engine.transition("src", kind, number, action, body.params(), CurrentUser.require());
    }
}
