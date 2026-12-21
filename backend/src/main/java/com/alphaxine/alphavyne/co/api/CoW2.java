package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 2 Controlling (FI, CO and PS worktree w57): CO-058 plans and actuals by quarter and by week, CO-011 roll-up of plan and actual up a cost-centre group hierarchy and the check against the standard hierarchy,
 * CO-057 planned allocation of a cycle onto a plan. Every rule that changes behaviour is behind a switch that is off by default; the reports read and change nothing. No statutory value ships.
 */
public final class CoW2 {
    private CoW2() {}

    /** CO-011: the hierarchy (COHIER number) that is the standard hierarchy of a company; every cost centre that carries plan or actual should be a member of it. Blank = none chosen. */
    public static final String CFG_STANDARD_HIERARCHY = "co.hierarchy.standard";
    /** CO-057: with this on, a plan allocation can create the allocated plan as a draft; off, it is a proposal only. */
    public static final String CFG_PLAN_ALLOCATION = "co.plan.allocation_enabled";

    /** CO-026: with this on, an internal order settles by its settlement rules (several receivers by share, partial amounts). Off: the single receiver of the order, as before. */
    public static final String CFG_SETTLEMENT_RULES = "co.order.settlement_rules";
    public static final String SETTLEMENT_RULE = "CO_SETTLEMENT_RULE", AREA = "CO_AREA";

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("co", AREA, "Controlling area (CO-001): a group of company codes that share one controlling currency and fiscal year variant. A company code belongs to at most one active area and its currency must be the area's. Held as data and shown on the area report; cost centres, orders and plans are still kept per company code (cross-company cost centres are a later step, see the approvals). None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("currency", "Controlling currency", Type.CURRENCY, true), new Field("companyCodes", "Company codes of the area, separated by commas", Type.TEXT, true), new Field("fiscalYearVariant", "Fiscal year variant (text, for example APR-MAR)", Type.TEXT, false)), "controllingarea"),
                new RefKind("co", SETTLEMENT_RULE, "Settlement rule of an internal order (CO-026): one receiver and its share in basis points. The active rules of an order must total 10000 to settle. Receivers are cost centres or other released internal orders of the same company; a G/L receiver (the code of its account-determination group) or an asset receiver (capex order only, an asset under construction) is refused unless its switch is on (CO-027, approvals A-200 and A-2167). Used only while co.order.settlement_rules is on; none ship",
                List.of(new Field("order", "Internal order (number)", Type.TEXT, true), Field.enumOf("receiverType", "Receiver is a (GL and ASSET only settle while co.order.settle_to_ledger / co.order.capitalise_to_auc are on; ASSET needs a fixed-asset capitalisation service)", true, "COST_CENTRE", "ORDER", "GL", "ASSET"), new Field("receiver", "Cost centre or internal order number", Type.TEXT, true),
                        new Field("shareBp", "Share in basis points (1 to 10000)", Type.NUMBER, true)), "settlementrule"));
    }

    public static final String P_PLAN_PERIODS = "co.planperiods.read", P_GROUP_ROLLUP = "co.grouprollup.read", P_PLAN_ALLOCATE = "co.planallocation.run", P_AREAS = "co.areas.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_PLAN_PERIODS, "View a plan against the actual by quarter or by week"),
                new PermissionDef(P_AREAS, "View the controlling areas with their company codes and currency"),
                new PermissionDef(P_GROUP_ROLLUP, "View plan and actual rolled up a cost-centre group hierarchy, and the cost centres that are not in the standard hierarchy"),
                new PermissionDef(P_PLAN_ALLOCATE, "Run an allocation cycle on a plan (planned allocation): see the proposal and, when co.plan.allocation_enabled is on, save it as a draft plan"));
    }
}
