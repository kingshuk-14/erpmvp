package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave A2 payables reports (document and reference permissions come from the types). */
@Component
public class FiA2PayPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_AP_REPORT, "View the vendor ageing with MSME due dates, the open vendor advances and the expense claim status report"));
    }
}
