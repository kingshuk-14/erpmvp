package com.alphaxine.alphavyne.platform.privacy.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the drill log document (ops.drill.read, create, update, signoff). */
@Component
public class OpsDrillPermissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return RecordPermissions.forModule(new OpsDrillTypes()); }
}
