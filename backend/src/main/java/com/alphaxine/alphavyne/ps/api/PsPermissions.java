package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PsPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "ps.module.access", BUDGET_READ = "ps.budget.read", LABOUR_READ = "ps.labourcost.read", LABOUR_BOOK = "ps.labourcost.book", WIP_READ = "ps.wip.read", LEDGER_RECON_READ = "ps.reconciliation.read";

    @Override
    public List<PermissionDef> permissions() {
        return withA1(RecordPermissions.forModule(new PsDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Project System module"), new PermissionDef(BUDGET_READ, "View budget against actual per project and WBS element"), new PermissionDef(LABOUR_READ, "View the labour cost of a project (approved hours at grade cost rates)"), new PermissionDef(LABOUR_BOOK, "Book approved timesheet hours as labour cost of a project"), new PermissionDef(WIP_READ, "View the unbilled revenue and WIP report and download its journal template (nothing is posted)"),
                new PermissionDef(LEDGER_RECON_READ, "View the read-only reconciliation of project actuals with the ledger (no postings)"),
                new PermissionDef(PsA1.P_UTIL_READ, "View utilisation, bench and billable hours of consultants"),
                new PermissionDef(PsDocTypes.P_TEMPLATE_USE, "Create a project and its activity network from a project template"), new PermissionDef(PsDocTypes.P_EVM_READ, "View earned value figures"), new PermissionDef(PsDocTypes.P_PORTFOLIO_READ, "View the multi-project portfolio roll-up"), new PermissionDef(PsDocTypes.P_BILL_ACTIVATE, "Activate or cancel a project billing plan"), new PermissionDef(PsDocTypes.P_BILL_INVOICE, "Mark milestones achieved and issue project invoices"),
                new PermissionDef(PsDocTypes.P_CO_APPROVE, "Approve or reject a change order"), new PermissionDef(PsDocTypes.P_GATE_DECIDE, "Pass or fail a stage gate"),
                new PermissionDef(PsDocTypes.P_NET_ANALYSE, "Run critical-path, schedule-risk and resource-loading analysis"), new PermissionDef(PsDocTypes.P_NET_LEVEL, "Level resources, apply the result and close or reopen a network"), new PermissionDef(PsDocTypes.P_NET_EXCHANGE, "Import and export schedules (MS Project XML, Primavera P6)")));
    }

    private static List<PermissionDef> withA1(List<PermissionDef> base) {
        java.util.List<PermissionDef> out = new java.util.ArrayList<>(base);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (PermissionDef d : base) seen.add(d.code());
        for (PermissionDef d : PsA1Types.permissions()) if (seen.add(d.code())) out.add(d);
        for (PermissionDef d : PsB1Types.permissions()) if (seen.add(d.code())) out.add(d);
        for (PermissionDef d : PsB2.permissions()) if (seen.add(d.code())) out.add(d);
        for (PermissionDef d : PsW1.permissions()) if (seen.add(d.code())) out.add(d);
        for (PermissionDef d : PsW2.permissions()) if (seen.add(d.code())) out.add(d);
        for (PermissionDef d : PsW3.permissions()) if (seen.add(d.code())) out.add(d);
        return out;
    }
}
