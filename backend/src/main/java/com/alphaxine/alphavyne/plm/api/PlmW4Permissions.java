package com.alphaxine.alphavyne.plm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W4 reports and tools of Product Lifecycle (each is enforced on an endpoint of PlmW4Controller). */
@Component
public class PlmW4Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return PlmW4.permissions(); }
}
