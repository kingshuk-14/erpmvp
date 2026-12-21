package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.ArrayList;
import java.util.List;

/**
 * Gap wave W3 Controlling (worktree w61): the single place where the W3 documents, reference kinds and permissions of Controlling are gathered (CoPa: CO-051; CoIc: CO-072; CoExtCost: CO-069; CoSegment: CO-031;
 * CoCostingSheet: CO-035, CO-021; CoTransfer: CO-032; CoAbc: CO-020; CoPlanning: CO-059; CoMfg: CO-034..042, CO-073). Every switch defaults to off. No statutory value ships.
 */
public final class CoW3 {
    private CoW3() {}

    /** CO-027: an internal order may settle to the ledger (G/L receiver) or capitalise to an asset under construction (capex order). Both off by default. */
    public static final String CFG_ORDER_TO_LEDGER = "co.order.settle_to_ledger", CFG_ORDER_TO_AUC = "co.order.capitalise_to_auc";

    /** CO-011: copy a hierarchy and change many of its nodes at once. */
    public static final String P_HIER_COPY = "co.hierarchy.copy", P_HIER_MASS = "co.hierarchy.masschange";

    public static List<DocType> docTypes() {
        List<DocType> out = new ArrayList<>(CoPa.docTypes());
        out.addAll(CoIc.docTypes());
        out.addAll(CoOverhead.docTypes());
        out.addAll(CoPayroll.docTypes());
        out.addAll(CoWip.docTypes());
        out.addAll(CoPriceChange.docTypes());
        return out;
    }

    public static List<RefKind> refKinds() {
        List<RefKind> out = new ArrayList<>(CoPa.refKinds());
        out.addAll(CoIc.refKinds());
        out.addAll(CoOverhead.refKinds());
        out.addAll(CoPayroll.refKinds());
        return out;
    }

    public static List<PermissionDef> permissions() {
        List<PermissionDef> out = new ArrayList<>(CoPa.permissions());
        out.addAll(CoIc.permissions());
        out.add(new PermissionDef(P_HIER_COPY, "Copy a Controlling hierarchy to a new one"));
        out.add(new PermissionDef(P_HIER_MASS, "Replace a member or move the nodes under a parent in a Controlling hierarchy in one step"));
        out.addAll(CoOverhead.permissions());
        out.addAll(CoPayroll.permissions());
        out.addAll(CoWip.permissions());
        out.addAll(CoPriceChange.permissions());
        return out;
    }
}
