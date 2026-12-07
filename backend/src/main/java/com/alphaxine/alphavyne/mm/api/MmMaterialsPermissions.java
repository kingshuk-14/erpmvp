package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the classification, e-catalogue and punch-out documents and configuration (the cart uses mm.pr.create of MmPermissions). */
@Component
public class MmMaterialsPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new MmMaterialsDocTypes(), new PermissionDef(MmMaterialsDocTypes.P_VENDOR_READ, "View vendor evaluation (scorecard, risk and thresholds)"),
                new PermissionDef(MmMaterialsDocTypes.P_VENDOR_SOURCE, "Send an approved requisition to sourcing and invite qualified vendors"),
                new PermissionDef(MmMaterialsDocTypes.P_FORECAST, "View demand forecasts"), new PermissionDef(MmMaterialsDocTypes.P_SUPRISK, "View supplier risk scores"),
                new PermissionDef(MmMaterialsDocTypes.P_SUBCON_ISSUE, "Issue components to a job-worker and return unused ones"), new PermissionDef(MmMaterialsDocTypes.P_SUBCON_RECEIVE, "Receive the finished sub-assembly from a job-worker"),
                new PermissionDef(MmMaterialsDocTypes.P_SUBCON_CLOSE, "Close a subcontracting order (reconcile and write off components left at the job-worker)"));
    }
}
