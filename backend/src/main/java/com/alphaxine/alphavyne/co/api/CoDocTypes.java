package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Controlling documents: cost-centre actuals, allocation cycles and runs, standard cost estimates and order settlements (CO-001, 003, 006 basics). */
@Component
public class CoDocTypes implements DocTypeProvider {
    public static final String MODULE = "co";
    public static final String ACTUAL = "COACTUAL", CYCLE = "ALLOCCYCLE", RUN = "ALLOCRUN", ESTIMATE = "COSTESTIMATE", SETTLEMENT = "ORDERSETTLEMENT", CC_ASSIGNMENT = "CC_ASSIGNMENT", INTORDER = "INTORDER", PLAN = "COPLAN", DRIVER = "CO_DRIVER", ACTIVITY = "CO_ACTIVITY", ABCRUN = "ABCRUN", HIERARCHY = "COHIER", COSTRUN = "COSTRUN", COST_RATE = "COST_RATE", DASH_LAYOUT = "DASH_LAYOUT";
    public static final String P_ACT_POST = "co.coactual.post", P_RUN_EXEC = "co.allocrun.execute", P_EST_CALC = "co.costestimate.calculate", P_EST_REL = "co.costestimate.release", P_CYCLE_ACT = "co.alloccycle.activate",
            P_ORDER_RELEASE = "co.intorder.release", P_ORDER_SETTLE = "co.intorder.settle", P_PLAN_APPROVE = "co.coplan.approve", P_ABC_EXEC = "co.abcrun.execute", P_HIER_ACT = "co.cohier.activate", P_COSTRUN_EXEC = "co.costrun.execute";

    @Override
    public List<DocType> docTypes() {
        DocType act = DocType.of(MODULE, ACTUAL, "Cost-centre actual").prefix("CA").statuses("POSTED", "REVERSED").initial("POSTED").editable().date("postingDate").currency("currency")
                .field(new Field("costCentre", "Cost centre", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Posting date", Type.DATE, true))
                .field(new Field("costElement", "Cost element (for example the expense account)", Type.TEXT, true)).field(new Field("amount", "Amount (minor units)", Type.MONEY, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("description", "Description", Type.TEXT, false)).field(Field.doc("internalOrder", "Internal order (optional; capex, R&D or campaign cost collector)", false, INTORDER)).amount("amount")
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", P_ACT_POST, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType cyc = DocType.of(MODULE, CYCLE, "Allocation cycle").prefix("ACY").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null)
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("senderCostCentre", "Sender cost centre", Type.TEXT, true))
                .field(Field.enumOf("method", "Cycle type: ASSESSMENT moves the whole balance as one secondary element (the original elements are lost); DISTRIBUTION keeps each original cost element on the receivers; REPOSTING (CO-018) is a distribution of a chosen range of primary cost elements only, so a wrongly assigned cost moves with its element (the range is required) (blank = ASSESSMENT)", false, "ASSESSMENT", "DISTRIBUTION", "REPOSTING"))
                .field(new Field("additionalSenders", "More sender cost centres, separated by commas (blank = the one sender above)", Type.TEXT, false))
                .field(new Field("elementFrom", "Allocate only cost elements from (inclusive; blank = all)", Type.TEXT, false)).field(new Field("elementTo", "... to (inclusive; blank = no upper limit)", Type.TEXT, false))
                .field(Field.enumOf("basis", "How the receivers share: WEIGHT (default), PERCENT (shares must total 10000 basis points), FIXED (a fixed amount per receiver), STAT_KEY (by the posted values of a statistical key figure)", false, "WEIGHT", "PERCENT", "FIXED", "STAT_KEY"))
                .field(Field.ref("statKey", "Statistical key figure (basis STAT_KEY)", false, CoA1.STAT_KEY))
                .line(new Field("receiverCostCentre", "Receiver cost centre", Type.TEXT, true)).line(new Field("weight", "Share (weight or basis points, whole number; not needed for FIXED or STAT_KEY)", Type.NUMBER, false)).line(new Field("fixedAmount", "Fixed amount (minor units; basis FIXED)", Type.MONEY, false))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_CYCLE_ACT)).transition(new Transition("activate", "Switch on", List.of("INACTIVE"), "ACTIVE", P_CYCLE_ACT)).build();
        DocType run = DocType.of(MODULE, RUN, "Allocation run").prefix("ARN").statuses("DRAFT", "EXECUTED", "REVERSED").editable("DRAFT").date("postingDate").currency(null)
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("cycle", "Allocation cycle", true, CYCLE)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true))
                .field(new Field("postingDate", "Posting date", Type.DATE, true))
                .transition(new Transition("execute", "Execute the allocation", List.of("DRAFT"), "EXECUTED", P_RUN_EXEC))
                .transition(new Transition("reverse", "Reverse", List.of("EXECUTED"), "REVERSED", P_RUN_EXEC)).build();
        DocType est = DocType.of(MODULE, ESTIMATE, "Standard cost estimate").prefix("CE").statuses("DRAFT", "CALCULATED", "RELEASED", "OBSOLETE").editable("DRAFT", "CALCULATED").plant("plant").date("costingDate").currency("currency")
                .field(new Field("material", "Product (material)", Type.MATERIAL, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("costingDate", "Costing date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .transition(new Transition("calculate", "Calculate (BOM, routing, prices, activity rates)", List.of("DRAFT", "CALCULATED"), "CALCULATED", P_EST_CALC))
                .transition(new Transition("release", "Release as the standard", List.of("CALCULATED"), "RELEASED", P_EST_REL)).build();
        DocType set = DocType.of(MODULE, SETTLEMENT, "Production order settlement").prefix("OS").statuses("SETTLED").initial("SETTLED").editable().date("settlementDate").currency("currency")
                .field(new Field("order", "Production order", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("material", "Product", Type.MATERIAL, true)).field(new Field("settlementDate", "Date", Type.DATE, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).build();
        DocType io = DocType.of(MODULE, INTORDER, "Internal order").prefix("IO").statuses("PLANNED", "RELEASED", "TECO", "CLOSED").initial("PLANNED").editable("PLANNED").date("validFrom").currency("currency")
                .field(new Field("name", "Name", Type.TEXT, true)).field(Field.enumOf("orderType", "Type", true, "CAPEX", "RD", "CAMPAIGN")).field(new Field("companyCode", "Company code", Type.COMPANY, true))
                .field(new Field("costCentre", "Responsible cost centre", Type.TEXT, true)).field(new Field("budget", "Budget (minor units, the most that may be collected)", Type.MONEY, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("receiverCostCentre", "Settlement receiver: cost centre (R&D and campaigns)", Type.TEXT, false))
                .field(Field.ref("orderTypeCode", "Order type of the order type master (needed when co.order.enforce_types is on)", false, CoA1.ORDER_TYPE)).field(Field.doc("parentOrder", "Parent order (hierarchy of orders; same company)", false, INTORDER)).field(new Field("validTo", "Valid to (no cost is collected after it; blank = open)", Type.DATE, false))
                .field(new Field("receiverAsset", "Settlement receiver: asset under construction (capex; recorded only, nothing is posted: approval A-200)", Type.TEXT, false)).amount("budget")
                .transition(new Transition("release", "Release (costs can be collected)", List.of("PLANNED"), "RELEASED", P_ORDER_RELEASE))
                .transition(new Transition("settle", "Settle the collected cost to the receiver", List.of("RELEASED", "TECO"), "RELEASED", P_ORDER_SETTLE, false, List.of(new Field("postingDate", "Settlement date", Type.DATE, true), new Field("amount", "Amount to settle (minor units; only with co.order.settlement_rules; blank = everything unsettled)", Type.MONEY, false))))
                .transition(new Transition("teco", "Technically complete (no more cost is collected; settle and close afterwards)", List.of("RELEASED"), "TECO", P_ORDER_RELEASE))
                .transition(new Transition("reopen", "Reopen a technically complete order", List.of("TECO"), "RELEASED", P_ORDER_RELEASE))
                .transition(new Transition("close", "Close (nothing may be left unsettled)", List.of("RELEASED", "TECO"), "CLOSED", P_ORDER_RELEASE)).build();
        DocType plan = DocType.of(MODULE, PLAN, "Budget or forecast version").prefix("PLN").statuses("DRAFT", "APPROVED", "SUPERSEDED").initial("DRAFT").editable("DRAFT").date(null).currency("currency")
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("year", "Year (YYYY)", Type.TEXT, true)).field(Field.enumOf("planKind", "Kind", true, "BUDGET", "FORECAST"))
                .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("version", "Version label (V1, V2 revised...; with co.plan.multi_version on, versions of one year and kind stay approved side by side and the labels must differ)", Type.TEXT, false))
                .field(new Field("basedOn", "Forecast saved from plan (set when a forecast is saved from the workbench)", Type.TEXT, false)).field(new Field("asOfMonth", "Forecast as of month (1-12; actuals before it)", Type.NUMBER, false)).field(new Field("omittedCredits", "Net credits left out of a saved forecast (minor units)", Type.NUMBER, false))
                .line(new Field("costCentre", "Cost centre", Type.TEXT, true)).line(new Field("costElement", "Cost element", Type.TEXT, true)).line(new Field("credit", "Planned credit per month (minor units; only on an ALLOCATION_ element: the allocation out of a planned allocation)", Type.MONEY, false)).line(Field.ref("driver", "Driver (blank = fixed amount only)", false, DRIVER))
                .line(new Field("driverQty", "Driver quantity per month (whole units)", Type.NUMBER, false)).line(new Field("rate", "Rate per driver unit (minor units)", Type.MONEY, false)).line(new Field("fixed", "Fixed amount per month (minor units)", Type.MONEY, false))
                .line(new Field("fromMonth", "From month (1-12)", Type.NUMBER, true)).line(new Field("toMonth", "To month (1-12)", Type.NUMBER, true))
                .transition(new Transition("approve", "Approve (an approved version of the same year and kind is superseded; goes through the approval chain configured for Budget or forecast version, if any)", List.of("DRAFT"), "APPROVED", P_PLAN_APPROVE, true)).build();
        DocType abc = DocType.of(MODULE, ABCRUN, "Activity-based costing run").prefix("ABC").statuses("DRAFT", "EXECUTED", "REVERSED").editable("DRAFT").date("postingDate").currency(null)
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true)).field(new Field("postingDate", "Posting date", Type.DATE, true))
                .line(Field.ref("activity", "Activity (configuration: pool cost centre and driver)", true, ACTIVITY)).line(new Field("costCentre", "Receiving cost centre", Type.TEXT, true))
                .line(new Field("costObject", "Cost object the driver quantity belongs to (product, customer, order...; optional label)", Type.TEXT, false)).line(new Field("driverQty", "Driver quantity consumed (whole units)", Type.NUMBER, true))
                .transition(new Transition("execute", "Execute: cost of each activity pool by driver quantity", List.of("DRAFT"), "EXECUTED", P_ABC_EXEC))
                .transition(new Transition("reverse", "Reverse", List.of("EXECUTED"), "REVERSED", P_ABC_EXEC)).build();
        DocType hier = DocType.of(MODULE, HIERARCHY, "Controlling hierarchy (cost-centre or profit-centre group)").prefix("CH").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null)
                .field(new Field("name", "Name", Type.TEXT, true)).field(Field.enumOf("hierarchyKind", "What the leaves are", true, "COST_CENTRE", "PROFIT_CENTRE"))
                .line(new Field("node", "Node code", Type.TEXT, true)).line(new Field("name", "Node name", Type.TEXT, true)).line(new Field("parent", "Parent node (blank = top level)", Type.TEXT, false)).line(new Field("member", "Cost centre or profit centre that sits at this node (optional)", Type.TEXT, false))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_HIER_ACT)).transition(new Transition("activate", "Switch on", List.of("INACTIVE"), "ACTIVE", P_HIER_ACT)).build();
        DocType crun = DocType.of(MODULE, COSTRUN, "Costing run (all products of a plant)").prefix("CR").statuses("DRAFT", "EXECUTED").editable("DRAFT").plant("plant").date("costingDate").currency("currency")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("costingDate", "Costing date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(Field.enumOf("release", "Release the estimates that calculate without problems (the previous standard of each product becomes obsolete)", true, "NO", "YES"))
                .transition(new Transition("execute", "Cost every product that has a released BOM", List.of("DRAFT"), "EXECUTED", P_COSTRUN_EXEC))
                .transition(new Transition("release_estimates", "Release the estimates this run calculated (CO-034: a separate step by a person; the previous standards become obsolete)", List.of("EXECUTED"), "EXECUTED", CoW1.P_COSTRUN_RELEASE)).build();
        List<DocType> all = new java.util.ArrayList<>(List.of(act, cyc, run, est, set, io, plan, abc, hier, crun));
        all.addAll(CoA1Types.docTypes());
        all.addAll(CoB1Types.docTypes());   // B1
        all.addAll(CoW3.docTypes());   // gap wave W3
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(baseRefKinds());
        all.addAll(CoA1Types.refKinds());
        all.addAll(CoB1Types.refKinds());   // B1
        all.addAll(CoB2.refKinds());   // B2
        all.addAll(CoW1.refKinds());   // wave 1
        all.addAll(CoW2.refKinds());   // wave 2
        all.addAll(CoW3.refKinds());   // wave W3
        return all;
    }

    private List<RefKind> baseRefKinds() {
        return List.of(new RefKind(MODULE, CC_ASSIGNMENT, "Cost-centre assignment (code = cost centre of the organisation structure: profit centre and activity price per hour)",
                List.of(new Field("name", "Name", Type.TEXT, false), new Field("profitCentre", "Profit centre (organisation unit code)", Type.TEXT, false), new Field("activityRatePerHour", "Activity price per hour (minor units)", Type.MONEY, false),
                        Field.ref("category", "Category (CO-010; recorded, enforced only with co.costcentre.enforce_master)", false, CoA1.CC_CATEGORY), new Field("responsible", "Responsible person", Type.TEXT, false), new Field("validFrom", "Valid from", Type.DATE, false),
                        new Field("validTo", "Valid to (blank = open)", Type.DATE, false), new Field("node", "Hierarchy node", Type.TEXT, false), new Field("currency", "Currency", Type.CURRENCY, false),
                        Field.enumOf("lockActual", "Lock primary actual postings (blank = NO)", false, "YES", "NO"), Field.enumOf("lockPlan", "Lock planning (blank = NO)", false, "YES", "NO")), "ccassignment"),
                new RefKind(MODULE, ACTIVITY, "Activities for activity-based costing: the cost centre that is the cost pool and the driver unit", List.of(new Field("name", "Name", Type.TEXT, true), new Field("costCentre", "Pool cost centre (organisation unit code)", Type.TEXT, true), new Field("driverUnit", "Driver unit (orders, set-ups, inspections...)", Type.TEXT, false)), "activity"),
                new RefKind(MODULE, DRIVER, "Planning drivers (headcount, machine hours, units sold...) used by driver-based budgets and forecasts", List.of(new Field("name", "Name", Type.TEXT, true), new Field("unit", "Unit", Type.TEXT, false)), "driver"),
                new RefKind(MODULE, COST_RATE, "Cost rates per employee grade (code = your rule id; the cost and bill rate per hour of a grade from a date: you supply every value, none ships; resolved at the date the work was done, so a new row never rewrites history)",
                        List.of(new Field("name", "Name", Type.TEXT, false), new Field("grade", "Grade (as on the employee)", Type.TEXT, true), new Field("costPerHour", "Cost rate per hour (minor units)", Type.MONEY, true), new Field("billPerHour", "Bill rate per hour (minor units; blank = none)", Type.MONEY, false),
                                new Field("currency", "Currency of both rates", Type.CURRENCY, true), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false),
                                new Field("companyCode", "Company code (blank = all)", Type.COMPANY, false)), "costrate"),
                new RefKind(MODULE, DASH_LAYOUT, "Published role dashboard layouts (code = the role: PMO, DELIVERY_HEAD, PM or FINANCE). Written only by the publish action of the role dashboards (permission co.dashboard.publish); nobody edits a layout in the pilot, so the update permission is held by no role",
                        List.of(new Field("name", "Name", Type.TEXT, false), new Field("template", "Template it was published from", Type.TEXT, false), new Field("widgets", "Widget ids, comma separated, in display order", Type.TEXT, true),
                                new Field("publishedBy", "Published by", Type.TEXT, false), new Field("publishedAt", "Published at", Type.TEXT, false)), "dashlayout"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(CC_ASSIGNMENT, "CC-ASSEMBLY", Map.of("name", "Assembly (demo)", "profitCentre", "PC-1000", "activityRatePerHour", 60_000L)),
                new RefSeed(CC_ASSIGNMENT, "CC-MACHINING", Map.of("name", "Machining (demo)", "profitCentre", "PC-1000", "activityRatePerHour", 90_000L)));
    }
}
