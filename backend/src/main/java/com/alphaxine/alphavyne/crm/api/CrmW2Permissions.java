package com.alphaxine.alphavyne.crm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W2 CRM reads and actions. (Document types and reference kinds get theirs from their definitions.) */
@Component
public class CrmW2Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return CrmW2.permissions(); }
}
