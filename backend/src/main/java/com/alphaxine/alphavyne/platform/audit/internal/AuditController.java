package com.alphaxine.alphavyne.platform.audit.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditPermissions;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/audit")
public class AuditController {
    private final AuditService service;

    public AuditController(AuditService service) { this.service = service; }

    @GetMapping("/events")
    @RequirePermission(AuditPermissions.EVENT_READ)
    public List<AuditStore.Row> events(@RequestParam(name = "module", required = false) String module,
                                       @RequestParam(name = "actor", required = false) String actor,
                                       @RequestParam(name = "objectType", required = false) String objectType,
                                       @RequestParam(name = "objectId", required = false) String objectId,
                                       @RequestParam(name = "limit", required = false) Integer limit) {
        return service.query(module, actor, objectType, objectId, limit);
    }
}
