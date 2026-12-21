package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiA1.*;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave A1 Finance endpoints (document and reference permissions come from the document types). */
@Component
public class FiA1Permissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_ASSET_SCHEDULE_READ, "View the fixed-asset movement schedule and the depreciation forecast"),
                new PermissionDef(P_ACCOUNT_UPDATE, "Change a G/L account after creation: rename, remap to the reporting lines, block or unblock for posting, set the deletion flag"),
                new PermissionDef(P_ALIAS_READ, "Resolve a legacy, group or country account number to the account of the operational chart"),
                new PermissionDef(P_RECURRING_RUN, "Run the recurring entries, accruals and deferrals of a period as a stand-alone batch"),
                new PermissionDef(P_ACCRUAL_REPORT, "View accruals and provisions by object (cost centre, project)"),
                new PermissionDef(P_TERMS_READ, "View the payment-terms due schedule of open items"),
                new PermissionDef(P_DUNNING_NOTICE, "View and print a dunning notice of an issued dunning run"));
    }
}
