package com.alphaxine.alphavyne.platform.audit.api;

/**
 * Append-only business audit trail. Joins the caller's transaction, so an audit entry exists exactly
 * when the change it describes was committed.
 */
public interface AuditLog {
    void record(AuditEvent event);
}
