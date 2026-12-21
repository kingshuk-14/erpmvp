package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * CO-069 payroll and employee cost to cost centres (extends A-401, which is DEFERRED with payroll): the lines of a POSTED payroll run become cost-centre actuals, each pay component at the cost element the MAP says,
 * on the cost centre the run line names. Controlling only: the ledger side is the payroll posting itself, nothing is posted twice. Fails closed: a component with no mapping, a line with no cost centre, a run that
 * is not posted, a currency that is not the company currency, and a run already transferred all refuse the whole transfer. No payroll engine ships, so nothing can be transferred until one does. Behind co.payroll_cost.enabled (default off).
 */
public final class CoPayroll {
    private CoPayroll() {}

    public static final String MAP = "CO_PAYROLL_MAP", TRANSFER = "CO_PAYROLL_COST";
    public static final String CFG_ENABLED = "co.payroll_cost.enabled", CFG_WITH_LABOUR = "co.payroll_cost.allow_with_labour_cost", CFG_LABOUR_COST = "ps.labour_cost.enabled";
    public static final String P_READ = "co.payrollcost.read";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_READ, "View what a posted payroll run would transfer to cost centres, and the lines it cannot transfer")); }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("co", MAP, "Payroll component mapping (CO-069): the cost element a payroll result component is booked to in Controlling, or EXCLUDE for a component that is not cost (for example a deduction shown as a result line). The component codes are those of the payroll engine. None ship (A-2177)",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("treatment", "Treatment", true, "COST", "EXCLUDE"), new Field("costElement", "Cost element (for COST)", Type.TEXT, false)), "payrollmap"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("co", TRANSFER, "Payroll cost transfer").prefix("PRC").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").optionalLines().date("postingDate").currency("currency").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("payRun", "Payroll run (a posted run of Human Capital)", Type.TEXT, true)).field(new Field("postingDate", "Posting date (blank = the run's period end)", Type.DATE, false))
                .field(new Field("currency", "Currency (set by the system)", Type.CURRENCY, false)).field(new Field("total", "Cost transferred (set by the system)", Type.MONEY, false))
                .transition(new Transition("post", "Transfer the payroll cost to the cost centres (goes through the approval chain configured for Payroll cost transfer, if any)", List.of("DRAFT"), "POSTED", "co.payrollcosttransfer.post", true))
                .transition(new Transition("reverse", "Reverse the transfer", List.of("POSTED"), "REVERSED", "co.payrollcosttransfer.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }
}
