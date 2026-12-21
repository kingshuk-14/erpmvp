package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CoW3Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return CoW3.permissions(); }
}
