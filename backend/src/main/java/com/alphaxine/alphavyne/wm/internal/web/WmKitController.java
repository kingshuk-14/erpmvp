package com.alphaxine.alphavyne.wm.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.wm.api.WmPermissions;
import com.alphaxine.alphavyne.wm.internal.service.KittingService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Production kitting (WM-006): the kit status of a production order and a pick wave for what is still missing. */
@RestController
@RequestMapping("/api/wm/kits")
public class WmKitController {
    private final KittingService kits;

    public WmKitController(KittingService kits) { this.kits = kits; }

    @GetMapping("/{order}")
    @RequirePermission(WmPermissions.KIT_READ)
    public Map<String, Object> status(@PathVariable("order") String order) { return kits.status(order, CurrentUser.require()); }

    @PostMapping("/{order}/wave")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(WmPermissions.KIT_READ)
    public Doc create(@PathVariable("order") String order) {
        Principal p = CurrentUser.require();
        if (!p.has("wm.wave.create")) throw new PlatformException.Forbidden("Your roles do not include wm.wave.create.");
        return kits.createKit(order, p);
    }
}
