package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permission of the quote costing advice (SD-010): it shows cost and margin history, so it is separate from reading orders. */
@Component
public class SdCostingPermissions implements PermissionProvider {
    public static final String COSTING_READ = "sd.costing.read";

    @Override
    public List<PermissionDef> permissions() { return List.of(new PermissionDef(COSTING_READ, "Get a quote costing suggestion (shows cost and margin history of past sales)")); }
}
