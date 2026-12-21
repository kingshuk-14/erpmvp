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
                                       @RequestParam(name = "action", required = false) String action,
                                       @RequestParam(name = "from", required = false) String from,
                                       @RequestParam(name = "to", required = false) String to,
                                       @RequestParam(name = "limit", required = false) Integer limit) {
        return service.query(module, actor, objectType, objectId, action, from, to, limit);
    }

    /** CSV of the filtered audit trail (base64 in JSON, like the other downloads). Audited. */
    @GetMapping("/export")
    @RequirePermission(AuditPermissions.EVENT_EXPORT)
    public java.util.Map<String, Object> export(@RequestParam(name = "module", required = false) String module, @RequestParam(name = "actor", required = false) String actor,
                                                @RequestParam(name = "objectType", required = false) String objectType, @RequestParam(name = "objectId", required = false) String objectId,
                                                @RequestParam(name = "action", required = false) String action, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        String csv = service.exportCsv(com.alphaxine.alphavyne.platform.security.CurrentUser.username(), module, actor, objectType, objectId, action, from, to, AuditService.EXPORT_MAX);
        return java.util.Map.of("filename", "audit-trail.csv", "contentType", "text/csv", "base64", java.util.Base64.getEncoder().encodeToString(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @GetMapping("/security/summary")
    @RequirePermission(AuditPermissions.SECURITY_READ)
    public java.util.Map<String, Object> securitySummary(@RequestParam(name = "days", required = false) Integer days) { return service.securitySummary(days == null ? 7 : days); }

    /** Pull feed for a SIEM: events after a cursor, oldest first (PLATFORM-121). */
    @GetMapping("/feed")
    @RequirePermission(AuditPermissions.EVENT_READ)
    public java.util.Map<String, Object> feed(@RequestParam(name = "module", required = false) String module, @RequestParam(name = "after", required = false) Long after,
                                              @RequestParam(name = "limit", required = false) Integer limit) {
        return service.feed(module, after, limit);
    }
}
