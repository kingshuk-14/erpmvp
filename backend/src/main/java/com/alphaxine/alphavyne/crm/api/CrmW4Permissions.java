package com.alphaxine.alphavyne.crm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W4 CRM actions. */
@Component
public class CrmW4Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return CrmW4.permissions(); }
}
