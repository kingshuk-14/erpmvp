package com.alphaxine.alphavyne.wm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W4 reports and the opening stock load of Warehouse Management. */
@Component
public class WmW4Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return WmW4.permissions(); }
}
