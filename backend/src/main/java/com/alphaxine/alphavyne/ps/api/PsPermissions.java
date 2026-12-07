package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PsPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "ps.module.access", BUDGET_READ = "ps.budget.read";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new PsDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Project System module"), new PermissionDef(BUDGET_READ, "View budget against actual per project and WBS element"),
                new PermissionDef(PsDocTypes.P_TEMPLATE_USE, "Create a project and its activity network from a project template"), new PermissionDef(PsDocTypes.P_EVM_READ, "View earned value figures"), new PermissionDef(PsDocTypes.P_PORTFOLIO_READ, "View the multi-project portfolio roll-up"), new PermissionDef(PsDocTypes.P_BILL_ACTIVATE, "Activate or cancel a project billing plan"), new PermissionDef(PsDocTypes.P_BILL_INVOICE, "Mark milestones achieved and issue project invoices"),
                new PermissionDef(PsDocTypes.P_CO_APPROVE, "Approve or reject a change order"), new PermissionDef(PsDocTypes.P_GATE_DECIDE, "Pass or fail a stage gate"),
                new PermissionDef(PsDocTypes.P_NET_ANALYSE, "Run critical-path, schedule-risk and resource-loading analysis"), new PermissionDef(PsDocTypes.P_NET_LEVEL, "Level resources, apply the result and close or reopen a network"), new PermissionDef(PsDocTypes.P_NET_EXCHANGE, "Import and export schedules (MS Project XML, Primavera P6)"));
    }
}
