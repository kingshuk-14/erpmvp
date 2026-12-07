package com.alphaxine.alphavyne.platform.audit.api;

import java.util.Map;

/** What happened, who did it, and (for data changes) the before/after state. Maps must be JSON-friendly. */
public record AuditEvent(String actor, String module, String action, String objectType, String objectId,
                         Map<String, Object> before, Map<String, Object> after, String detail) {

    public static AuditEvent of(String actor, String module, String action, String objectType, String objectId) {
        return new AuditEvent(actor, module, action, objectType, objectId, null, null, null);
    }

    public AuditEvent withBefore(Map<String, Object> b) {
        return new AuditEvent(actor, module, action, objectType, objectId, b, after, detail);
    }

    public AuditEvent withAfter(Map<String, Object> a) {
        return new AuditEvent(actor, module, action, objectType, objectId, before, a, detail);
    }

    public AuditEvent withDetail(String d) {
        return new AuditEvent(actor, module, action, objectType, objectId, before, after, d);
    }
}
