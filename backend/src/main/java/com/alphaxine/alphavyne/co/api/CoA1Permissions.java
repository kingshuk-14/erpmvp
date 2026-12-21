package com.alphaxine.alphavyne.co.api;


import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave A1 Controlling reports (document and reference permissions come from the document types). */
@Component
public class CoA1Permissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        java.util.List<PermissionDef> all = new java.util.ArrayList<>(CoB1Types.permissions());
        all.addAll(a1());
        return all;
    }

    private static List<PermissionDef> a1() {
        return List.of(new PermissionDef(CoA1.P_RECON_READ, "View the FI-CO reconciliation (ledger expense against Controlling actuals by account and period)"),
                new PermissionDef(CoA1.P_LINES_READ, "View cost-centre line items with the document each came from"),
                new PermissionDef(CoA1.P_PERIOD_READ, "View the cost-centre period report (cost elements by month, against a plan version)"),
                new PermissionDef(CoA1.P_ALLOC_TEST, "Run an allocation cycle as a test: the postings it would make, nothing is written"),
                new PermissionDef(CoA1.P_SEQ_CHECK, "View the period-end check of an allocation sequence"),
                new PermissionDef(CoA1.P_PC_RESOLVE, "Resolve the profit centre of a cost centre, order, project, material or customer"));
    }
}
