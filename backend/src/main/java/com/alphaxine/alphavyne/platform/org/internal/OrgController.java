package com.alphaxine.alphavyne.platform.org.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.org.api.OrgPermissions;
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

@RestController
@RequestMapping("/api/org")
public class OrgController {
    private final OrgService service;

    public OrgController(OrgService service) { this.service = service; }

    @GetMapping("/units")
    @RequirePermission(OrgPermissions.UNIT_READ)
    public List<OrgUnit> list(@RequestParam(name = "type") String type) {
        OrgUnitType t = OrgUnitType.parse(type);
        if (t == null) throw new PlatformException.BadRequest("Unknown unit type.");
        return service.list(t, CurrentUser.require());
    }

    @PostMapping("/units")
    @RequirePermission(OrgPermissions.UNIT_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public OrgUnit create(@RequestBody OrgService.UnitRequest r) { return service.create(r, CurrentUser.require()); }

    @PutMapping("/units/{type}/{key}")
    @RequirePermission(OrgPermissions.UNIT_UPDATE)
    public OrgUnit update(@PathVariable("type") String type, @PathVariable("key") String key, @RequestBody OrgService.UnitUpdate r) {
        OrgUnitType t = OrgUnitType.parse(type);
        if (t == null) throw new PlatformException.BadRequest("Unknown unit type.");
        return service.update(t, key, r, CurrentUser.require());
    }
}
