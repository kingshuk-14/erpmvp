package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W2 Materials reads. (Document types get theirs from their definitions.) */
@Component
public class MmW2Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return MmW2.permissions(); }
}
