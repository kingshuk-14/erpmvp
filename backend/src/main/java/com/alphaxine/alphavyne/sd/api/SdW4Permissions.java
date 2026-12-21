package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave W4 Sales reads. (Reference kinds get theirs from their definitions.) */
@Component
public class SdW4Permissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return SdW4.permissions(); }
}
