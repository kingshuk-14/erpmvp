package com.alphaxine.alphavyne.platform.audit.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class AuditPermissions implements PermissionProvider {
    public static final String EVENT_READ = "audit.event.read", EVENT_EXPORT = "audit.event.export", SECURITY_READ = "audit.security.read";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(EVENT_READ, "View the audit trail"), new PermissionDef(EVENT_EXPORT, "Download the filtered audit trail as CSV (the download is itself written to the audit trail)"),
                new PermissionDef(SECURITY_READ, "Security events review: sign-in failures, locks, role and scope changes, per day (PLATFORM-121)"));
    }
}
