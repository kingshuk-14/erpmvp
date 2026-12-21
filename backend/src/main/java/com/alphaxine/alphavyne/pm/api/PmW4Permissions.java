package com.alphaxine.alphavyne.pm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W4 Plant Maintenance reads and actions. */
@Component
public class PmW4Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return PmW4.permissions(); }
}
