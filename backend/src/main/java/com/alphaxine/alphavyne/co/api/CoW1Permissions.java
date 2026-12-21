package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CoW1Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return CoW1.permissions(); }
}
