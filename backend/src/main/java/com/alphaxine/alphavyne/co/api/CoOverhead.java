package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * CO-021 overhead costing (also the rules behind PS-024 project surcharges): a RULE adds a percentage of the cost collected on an object (internal order, cost centre or project) to that object under an overhead
 * cost element, and credits an absorbing cost centre. Rules run in sequence order; a later rule may name the overhead element of an earlier one in its base (multi-level surcharge). The percentage is the customer's
 * decision (A-2175): no rule ships. A run is a true-up to a date: charge = rate times the base to date, less what the rule already charged, so a second run charges only late postings and a run is never doubled.
 * Controlling only: nothing is posted to the ledger. Behind co.overhead.enabled (default off).
 */
public final class CoOverhead {
    private CoOverhead() {}

    public static final String RULE = "CO_OVERHEAD_RULE", RUN = "CO_OVERHEAD_RUN";
    public static final String CFG_ENABLED = "co.overhead.enabled";
    public static final String P_READ = "co.overhead.read";
    public static final String[] OBJECT_TYPES = {"ORDER", "COST_CENTRE", "PROJECT", "PRODUCT"};
    /** The virtual cost elements of a product cost estimate that a PRODUCT rule takes as its base (CO-035). */
    public static final String EL_MATERIAL = "MATERIAL", EL_ACTIVITY = "ACTIVITY";
    public static final String P_COMPONENTS = "co.costcomponents.read";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_READ, "View the overhead that the costing rules would charge on internal orders and cost centres up to a date"), new PermissionDef(P_COMPONENTS, "View a product cost estimate split into cost components with the overhead rules applied")); }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("co", RULE, "Overhead rule (CO-021, PS-024, CO-035): a percentage of the cost of the base cost elements charged to the object under the debit element, absorbed on the credit cost centre under the credit element. None ship",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("objectType", "Charged on (PRODUCT: the cost components of a cost estimate, base MATERIAL and ACTIVITY, read only)", true, OBJECT_TYPES), new Field("sequence", "Sequence (lower runs first; a rule may use the overhead element of a lower one in its base)", Type.NUMBER, true),
                        new Field("baseElements", "Base cost elements, separated by commas (blank = all elements that are not overhead)", Type.TEXT, false), new Field("rateBp", "Rate in basis points of the base (the rate is a customer decision: A-2175)", Type.NUMBER, true),
                        new Field("debitElement", "Overhead cost element charged to the object", Type.TEXT, true), new Field("creditElement", "Cost element of the absorbing credit", Type.TEXT, true), new Field("creditCostCentre", "Cost centre that absorbs the overhead (credited)", Type.TEXT, true),
                        new Field("orderType", "Only orders of this type (CAPEX, RD, CAMPAIGN; blank = all; ORDER rules)", Type.TEXT, false), new Field("costCentre", "The cost centre charged (COST_CENTRE rules)", Type.TEXT, false),
                        new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "overheadrule"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("co", RUN, "Overhead run").prefix("OHR").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").optionalLines().date("postingDate").currency("currency").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.enumOf("objectType", "Charged on (project overhead is run on the project)", true, "ORDER", "COST_CENTRE")).field(new Field("object", "One order or cost centre (blank = all it applies to)", Type.TEXT, false))
                .field(new Field("postingDate", "Charge up to and including (also the posting date)", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("total", "Overhead charged by this run (set by the system)", Type.MONEY, false))
                .transition(new Transition("post", "Charge the overhead (goes through the approval chain configured for Overhead run, if any)", List.of("DRAFT"), "POSTED", "co.overheadrun.post", true))
                .transition(new Transition("reverse", "Reverse the overhead this run charged", List.of("POSTED"), "REVERSED", "co.overheadrun.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }
}
