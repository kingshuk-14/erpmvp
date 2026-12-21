package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave A2 ledger dimension reports (the rule reference kind gets its own read and update permissions from its definition). */
@Component
public class FiLedgerDimPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(FiLedgerDims.P_REPORT_READ, "View and export the ledger by dimension: trial balance and profit and loss by profit centre, segment, project, cost centre and practice"));
    }
}
