package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class FiAssetPermissions implements PermissionProvider {
    /** Coarse gate of the generic document endpoints; the DocEngine then enforces the permission of each document type and action. */
    public static final String DOCUMENTS_ACCESS = "fi.document.access";
    public static final String REGISTER_READ = "fi.assetregister.read";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new FiDocTypes(), new PermissionDef(REGISTER_READ, "View the fixed-asset register"),
                new PermissionDef(FiDocTypes.CLOSERUN_OVERRIDE, "Sign off any manual period-end close task, not only your own"), new PermissionDef(DOCUMENTS_ACCESS, "Open the Finance document screens (fixed assets, depreciation runs)"));
    }
}
