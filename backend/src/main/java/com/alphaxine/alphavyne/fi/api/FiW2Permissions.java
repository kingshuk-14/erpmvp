package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class FiW2Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return FiW2.permissions(); }
}
