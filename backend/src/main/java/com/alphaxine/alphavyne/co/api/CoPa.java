package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave W3 (CO-051): configurable profitability analysis. An OPERATING CONCERN (PA_CONCERN) owns its CHARACTERISTICS (PA_CHARACTERISTIC: product, customer, project, profit centre, region, industry ... any
 * name; the source says which transfer fills it), its VALUE FIELDS (PA_VALUE_FIELD: revenue, cost, quantity ...) and DERIVATION rules (PA_DERIVATION: a value of one characteristic fills another). Lines
 * (COPA_LINE) carry the characteristic values and the amounts per value field; they come from the transfer of sales, project and cost-centre facts, from settlement of cost objects to a profitability segment
 * (PS-034, CO-046) and from nothing else. Nothing ships: no concern, no characteristic, no rule. Behind co.pa.enabled (default off).
 */
public final class CoPa {
    private CoPa() {}

    public static final String CONCERN = "PA_CONCERN", CHARACTERISTIC = "PA_CHARACTERISTIC", VALUE_FIELD = "PA_VALUE_FIELD", DERIVATION = "PA_DERIVATION", LINE = "COPA_LINE";
    public static final String CFG_ENABLED = "co.pa.enabled";
    /** Where a characteristic gets its value from at transfer time. */
    public static final String[] CHAR_SOURCES = {"PRODUCT", "CUSTOMER", "CHANNEL", "PROJECT", "PROFIT_CENTRE", "COST_CENTRE", "SEGMENT", "ORDER", "DERIVED", "MANUAL"};
    /** Which fact a value field takes in the costing-based transfer (FACT kinds of ProfitabilitySource, plus ACTUAL for the account-based transfer and SETTLEMENT for settled cost). */
    public static final String[] FACT_KINDS = {"REVENUE", "COGS", "PROJECT_COST", "LABOUR_COST", "ACTUAL", "SETTLEMENT", "NONE"};
    public static final String P_READ = "co.copa.read", P_TRANSFER = "co.copa.transfer";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_READ, "View profitability analysis by the characteristics and value fields of an operating concern, and download it as CSV"),
                new PermissionDef(P_TRANSFER, "Transfer sales, project and cost-centre facts into an operating concern (and reverse a transfer)"));
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("co", CONCERN, "Operating concern (CO-051): the currency and the way its lines are filled, COSTING (revenue and cost facts of sales and projects) or ACCOUNT (posted cost-centre actuals by cost element). Lines of another currency are not transferred. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("currency", "Currency of every line", Type.CURRENCY, true), Field.enumOf("basis", "Basis of the transfer", true, "COSTING", "ACCOUNT"),
                                new Field("settlementValueField", "Value field that receives cost settled to a segment of this concern (code of a value field)", Type.TEXT, false)), "paconcern"),
                new RefKind("co", CHARACTERISTIC, "Characteristic of an operating concern (CO-051): a way to analyse (product, customer, region, industry, sales organisation, product group ...). SOURCE says what fills it at transfer; DERIVED and MANUAL ones are filled by derivation rules or by the settlement rule. None ship",
                        List.of(new Field("concern", "Operating concern", Type.TEXT, true), new Field("name", "Name", Type.TEXT, true), Field.enumOf("source", "Filled from", true, CHAR_SOURCES), new Field("maxLength", "Longest value in characters (blank = 40)", Type.NUMBER, false),
                                new Field("allowedValues", "Allowed values, separated by commas (blank = any)", Type.TEXT, false), Field.enumOf("required", "A line must carry a value", false, "YES", "NO")), "pacharacteristic"),
                new RefKind("co", VALUE_FIELD, "Value field of an operating concern (CO-051): a column of amounts (revenue, cost of goods, project cost, quantity ...). SIGN says whether it adds to (PLUS) or reduces (MINUS) the margin; FACT is the fact it takes in the costing-based transfer; the cost element range is used by the account-based transfer. None ship",
                        List.of(new Field("concern", "Operating concern", Type.TEXT, true), new Field("name", "Name", Type.TEXT, true), Field.enumOf("sign", "Effect on the margin", true, "PLUS", "MINUS", "NONE"), Field.enumOf("fact", "Takes the fact", true, FACT_KINDS),
                                new Field("elementFrom", "Cost elements from (inclusive; account-based transfer)", Type.TEXT, false), new Field("elementTo", "... to (inclusive)", Type.TEXT, false)), "pavaluefield"),
                new RefKind("co", DERIVATION, "Derivation rule of an operating concern (CO-051): when characteristic SOURCE has the value SOURCE VALUE (a trailing * means starts with) and TARGET is empty, TARGET gets TARGET VALUE. Rules run in PRIORITY order, the first match wins. None ship",
                        List.of(new Field("concern", "Operating concern", Type.TEXT, true), new Field("target", "Characteristic to fill (code)", Type.TEXT, true), new Field("sourceChar", "Characteristic to read (code)", Type.TEXT, true), new Field("sourceValue", "Value read (exact, or a prefix with * at the end)", Type.TEXT, true),
                                new Field("targetValue", "Value written", Type.TEXT, true), new Field("priority", "Priority (lower runs first)", Type.NUMBER, true)), "paderivation"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("co", LINE, "Profitability line").prefix("PA").statuses("POSTED", "REVERSED").initial("POSTED").editable().date("postingDate").currency("currency")
                .field(new Field("concern", "Operating concern", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Posting date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("source", "Source (what the line came from)", Type.TEXT, true)).field(new Field("characteristics", "Characteristic values, KEY=VALUE separated by semicolons (read only; lines are created by the transfer and by settlement)", Type.TEXT, false))
                .transition(new Transition("reverse", "Reverse the line (it leaves every report)", List.of("POSTED"), "REVERSED", "co.copaline.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }
}
