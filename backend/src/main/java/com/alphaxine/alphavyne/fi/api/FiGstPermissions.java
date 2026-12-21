package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the GST determination (A-1303); each reference kind gets its own read and update permission from its definition. */
@Component
public class FiGstPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(FiGst.P_GST_READ, "View the GST setup status and the configuration check"),
                new PermissionDef(FiGst.P_GST_DETERMINE, "Preview a GST determination (nothing is posted)"),
                new PermissionDef(FiGst.P_GST_REPORT, "View and export the input tax credit workings and the tax liability register"));
    }
}
