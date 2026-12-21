package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.api.SrcW3;
import com.alphaxine.alphavyne.src.api.SrcW4;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import com.alphaxine.alphavyne.src.internal.service.SrcW2Service;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Wave W4 supplier portal: files on the supplier's own draft bid (SRC-019) and supplier change requests (SRC-023). Every row is the caller's own vendor's. */
@RestController
@RequestMapping("/api/src/w4/portal")
public class SrcW4Controller {
    private final PortalService portal;
    private final SrcW2Service w2;
    private final ConfigApi config;

    public SrcW4Controller(PortalService portal, SrcW2Service w2, ConfigApi config) { this.portal = portal; this.w2 = w2; this.config = config; }

    public record FileBody(String name, String contentType, String base64) {}

    private void requireFiles() { if (!config.bool(SrcW3.CFG_FILES, null)) throw new PlatformException.Conflict("Files on bids are switched off (configuration " + SrcW3.CFG_FILES + ")."); }

    @PostMapping("/events/{number}/bid/files")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Object upload(@PathVariable("number") String number, @RequestBody FileBody b) {
        requireFiles();
        Principal p = CurrentUser.require();
        String bid = portal.draftBidNumber(p, number);
        byte[] bytes;
        try { bytes = java.util.Base64.getDecoder().decode(b.base64() == null ? "" : b.base64()); } catch (IllegalArgumentException e) { throw new PlatformException.Invalid("The file content is not valid base64."); }
        return w2.attach(SrcDocTypes.BID, bid, b.name(), b.contentType(), bytes, p);
    }

    @GetMapping("/events/{number}/bid/files")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Object files(@PathVariable("number") String number) {
        requireFiles();
        String bid = portal.myBidNumber(CurrentUser.require(), number);
        return bid == null ? List.of() : w2.filesOf(SrcDocTypes.BID, bid);
    }

    public record ChangeBody(String changeKind, String fieldName, String currentValue, String proposedValue, String reason) {}

    @PostMapping("/supplier-changes")
    @RequirePermission(SrcW4.P_PORTAL_CHANGE)
    public Doc raise(@RequestBody ChangeBody b) {
        if (!config.bool(SrcW3.CFG_CHANGES, null)) throw new PlatformException.Conflict("Supplier change requests are switched off (configuration " + SrcW3.CFG_CHANGES + ").");
        return portal.raiseSupplierChange(CurrentUser.require(), b.changeKind(), b.fieldName(), b.currentValue(), b.proposedValue(), b.reason());
    }

    @GetMapping("/supplier-changes")
    @RequirePermission(SrcW4.P_PORTAL_CHANGE)
    public List<Map<String, Object>> mine() {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Doc d : portal.mySupplierChanges(CurrentUser.require())) out.add(Data.mapOf("number", d.number(), "status", d.status(), "changeKind", Data.str(d.data(), "changeKind"), "fieldName", Data.str(d.data(), "fieldName"), "proposedValue", Data.str(d.data(), "proposedValue"), "reason", Data.str(d.data(), "reason")));
        return out;
    }
}
