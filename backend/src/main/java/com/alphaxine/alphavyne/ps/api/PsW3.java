package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.ArrayList;
import java.util.List;

/**
 * Gap wave W3 Project System (worktree w61): PS-034 settlement of project cost to receivers (settlement profile and rules, settlement runs, reversal), PS-030 billing corrections (credit of a stage invoice, refund of
 * the unrecovered advance, reduction of the contract, corrected invoice), PS-031 foreign-currency billing and intercompany billing, PS-062 recharge of cross-entity labour, PS-024 overhead and interest residuals. Every rule
 * that changes behaviour is behind a switch that is off by default; the reports read and change nothing. No statutory value ships.
 */
public final class PsW3 {
    private PsW3() {}

    public static final String SETTLEMENT = "PSSETTLEMENT", SETTLEMENT_PROFILE = "PS_SETTLEMENT_PROFILE", SETTLEMENT_RULE = "PS_SETTLEMENT_RULE";
    /** Receivers a settlement rule can name. COST_CENTRE, ORDER and SEGMENT are Controlling; GL is a ledger posting; ASSET is capitalisation through Fixed Assets. */
    public static final String[] RECEIVER_TYPES = {"COST_CENTRE", "ORDER", "SEGMENT", "GL", "ASSET"};

    /** PS-034: settlement runs can be created and posted. Off (default): the project stays as it is today and nothing is settled. */
    public static final String CFG_SETTLEMENT = "ps.settlement.enabled";
    /** PS-034: a rule with a GL receiver may post to the ledger (event PS_SETTLEMENT_GL, receiver account by account determination). Off (default): GL receivers are refused. Raises approval A-2160. */
    public static final String CFG_SETTLE_GL = "ps.settlement.gl_enabled";
    /** PS-034, CO-046: a rule with an ASSET receiver capitalises through the Fixed Assets port; refused while that port is not available. */
    public static final String CFG_SETTLE_ASSET = "ps.settlement.asset_enabled";
    /** PS-034: a project cannot be closed while it has unsettled cost (the close check UNSETTLED_COST blocks; with ps.close.enforce_checks off it only warns). */
    public static final String CFG_SETTLE_BEFORE_CLOSE = "ps.settlement.require_before_close";
    /** Cost element of the credit a settlement posts at the project cost centre. Blank = SETTLEMENT_SENT. */
    public static final String CFG_SETTLE_ELEMENT = "ps.settlement.cost_element";

    /** PS-030: credit notes, advance refund and billing correction on a billing plan (off by default). */
    public static final String CFG_BILL_CORRECTIONS = "ps.billing.corrections_enabled";
    public static final String P_SETTLEMENT_REPORT = "ps.settlementreport.read", P_RECHARGE_READ = "ps.crossrecharge.read", P_RECHARGE_DRAFT = "ps.crossrecharge.draft";
    /** PS-062: cost of project labour done by employees of another company code, proposed as intercompany recharge drafts. Off by default. */
    /** PS-031: project result shown in a second currency. Off by default. */
    public static final String CFG_FX_MARGIN = "ps.fx.margin_enabled", CFG_FX_RATE_TYPE = "ps.fx.rate_type", P_FX_READ = "ps.fxmargin.read";
    public static final String CFG_CROSS_RECHARGE = "ps.recharge.cross_entity_enabled";
    /** PS-024: overhead surcharge on project cost by the overhead rules of Controlling (CO-021); the same switch co.overhead.enabled applies. */
    public static final String OVERHEAD = "PS_OVERHEAD", P_OVERHEAD_READ = "ps.overhead.read";

    public static List<DocType> docTypes() {
        List<DocType> out = new ArrayList<>();
        out.add(DocType.of("ps", SETTLEMENT, "Project settlement").prefix("PSS").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").optionalLines().date("postingDate").currency("currency").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(new Field("postingDate", "Settlement date (cost booked up to this date is settled)", Type.DATE, true))
                .field(new Field("currency", "Currency (the project currency; set by the system)", Type.CURRENCY, false)).field(new Field("wbs", "Settle only this WBS element and below (blank = the whole project)", Type.TEXT, false))
                .field(Field.ref("profile", "Settlement profile (blank = none; rules then apply as they are)", false, SETTLEMENT_PROFILE)).field(Field.enumOf("partial", "Settle what has a rule and leave the rest (default NO: a WBS element with cost and no rule is an error)", false, "NO", "YES"))
                .field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("wbs", "WBS element the cost comes from", Type.TEXT, false)).line(new Field("receiverType", "Receiver type", Type.TEXT, false)).line(new Field("receiver", "Receiver", Type.TEXT, false)).line(new Field("amount", "Amount settled to the receiver (minor units; set by the system)", Type.MONEY, false))
                .line(new Field("rule", "Settlement rule", Type.TEXT, false)).line(new Field("ledgerDocument", "Ledger document (GL and asset receivers)", Type.TEXT, false))
                .transition(new Transition("post", "Post the settlement (clears the project cost centre and posts the receivers; goes through the approval chain configured for Project settlement, if any)", List.of("DRAFT"), "POSTED", "ps.pssettlement.post", true))
                .transition(new Transition("reverse", "Reverse the settlement (the cost becomes unsettled again)", List.of("POSTED"), "REVERSED", "ps.pssettlement.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
        out.add(DocType.of("ps", OVERHEAD, "Project overhead run").prefix("PSO").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").optionalLines().date("postingDate").currency("currency").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(new Field("postingDate", "Charge up to and including (also the posting date)", Type.DATE, true))
                .field(new Field("currency", "Currency (the project currency; set by the system)", Type.CURRENCY, false)).field(new Field("total", "Overhead charged by this run (set by the system)", Type.MONEY, false))
                .transition(new Transition("post", "Charge the overhead to the leaf WBS elements (goes through the approval chain configured for Project overhead run, if any)", List.of("DRAFT"), "POSTED", "ps.psoverhead.post", true))
                .transition(new Transition("reverse", "Reverse the overhead of this run", List.of("POSTED"), "REVERSED", "ps.psoverhead.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
        return out;
    }

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_OVERHEAD_READ, "View the overhead the overhead rules would charge on a project up to a date"),
                new PermissionDef(P_SETTLEMENT_REPORT, "View the unsettled cost of a project by WBS element against its settlement rules, and its settlements"),
                new PermissionDef(P_FX_READ, "View the result of a project in a second currency (at the rate of each document date and at the report date)"),
                new PermissionDef(P_RECHARGE_READ, "View the project labour done by employees of another company code and the intercompany recharge it would need"),
                new PermissionDef(P_RECHARGE_DRAFT, "Create intercompany recharge drafts from the labour of a project (PS-062); posting them needs co.icrecharge.post"));
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("ps", SETTLEMENT_PROFILE, "Settlement profile (PS-034): which receiver types a settlement may use and which cost elements it settles (the source structure). A profile restricts; the rules decide who receives. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("receiverTypes", "Allowed receiver types, separated by commas (COST_CENTRE, ORDER, SEGMENT, GL, ASSET)", Type.TEXT, true),
                                new Field("elementFrom", "Settle only cost elements from (inclusive; blank = all)", Type.TEXT, false), new Field("elementTo", "... to (inclusive)", Type.TEXT, false), Field.enumOf("allowPartial", "A WBS element without a rule is left unsettled instead of being an error", false, "NO", "YES")), "settlementprofile"),
                new RefKind("ps", SETTLEMENT_RULE, "Settlement rule (PS-034): where the cost of a project (or one WBS element and below) goes: a receiver and its share in basis points. The active rules of one scope must total 10000 to settle. GL receiver = the settlement category, which selects the receiver account in account determination; ASSET receiver = the asset or asset under construction; SEGMENT receiver = the operating concern, characteristics as KEY=VALUE;KEY=VALUE. None ship",
                        List.of(new Field("project", "Project number", Type.TEXT, true), new Field("wbs", "WBS element (blank = the whole project; a rule on an element covers the elements below it)", Type.TEXT, false), Field.ref("profile", "Settlement profile (blank = applies with any profile)", false, SETTLEMENT_PROFILE),
                                Field.enumOf("receiverType", "Receiver is a", true, RECEIVER_TYPES), new Field("receiver", "Cost centre, internal order, operating concern, settlement category or asset", Type.TEXT, true), new Field("characteristics", "Characteristic values for a SEGMENT receiver (KEY=VALUE;KEY=VALUE)", Type.TEXT, false),
                                new Field("valueField", "Value field for a SEGMENT receiver (blank = the concern's settlement value field)", Type.TEXT, false), new Field("shareBp", "Share in basis points (1 to 10000)", Type.NUMBER, true), new Field("validFrom", "Valid from (blank = always)", Type.DATE, false), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "settlementrule"));
    }
}
