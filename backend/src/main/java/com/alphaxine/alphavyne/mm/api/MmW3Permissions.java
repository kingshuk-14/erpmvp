package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W3 Materials reads and actions. (Document types and reference kinds get theirs from their definitions.) */
@Component
public class MmW3Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return MmW3.permissions(); }
}
