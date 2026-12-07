package com.alphaxine.alphavyne.platform.audit.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class AuditPermissions implements PermissionProvider {
    public static final String EVENT_READ = "audit.event.read";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(EVENT_READ, "View the audit trail"));
    }
}
