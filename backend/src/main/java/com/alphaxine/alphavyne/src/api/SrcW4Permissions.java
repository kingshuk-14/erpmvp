package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W4 Sourcing portal actions. */
@Component
public class SrcW4Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return SrcW4.permissions(); }
}
