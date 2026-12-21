package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class FiW3Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return FiW3.permissions(); }
}
