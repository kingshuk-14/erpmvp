package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W3 Sourcing reads and actions. */
@Component
public class SrcW3Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return SrcW3.permissions(); }
}
