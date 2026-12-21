package com.alphaxine.alphavyne.crm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave B2 CRM reads. (The document types and reference kinds get theirs from their definitions; the CRM provider is not changed.) */
@Component
public class CrmB2Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return CrmB2.permissions(); }
}
