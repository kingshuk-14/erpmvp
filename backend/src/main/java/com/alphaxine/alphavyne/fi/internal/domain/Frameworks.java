package com.alphaxine.alphavyne.fi.internal.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Presentation definitions for the two reporting frameworks. The same postings feed both ledgers;
 * each account maps to one line key per framework (see {@link ChartOfAccounts}).
 *
 *  - IND_AS : Schedule III (Division II), Companies Act 2013 layout
 *  - US_GAAP: classified balance sheet and functional income statement
 */
public final class Frameworks {
    private Frameworks() {}

    public record Line(String key, String label) {}

    public record Block(String title, List<Line> lines) {}

    public record Term(String id, int sign) {}

    /** t = "h" header, "l" ledger line, "c" calculation. */
    public record Row(String t, String key, String id, String label, List<Term> terms, boolean total) {}

    public record Definition(
            Ledger id,
            String name,
            String longName,
            String retainedKey,
            List<Block> assets,
            List<Block> equityLiab,
            List<Row> incomeStatement,
            String profitId,
            List<String> notes) {}

    public enum Side { ASSET, EQLIAB, INCOME, EXPENSE }

    private static final Set<String> INCOME_KEYS = Set.of("REV_OPS", "OTHER_INCOME", "G_REV", "G_OTHER_INC");

    private static Line ln(String k, String label) { return new Line(k, label); }

    private static Row h(String label) { return new Row("h", null, null, label, null, false); }

    private static Row l(String key, String label) { return new Row("l", key, null, label, null, false); }

    private static Row c(String id, String label, boolean total, Term... terms) {
        return new Row("c", null, id, label, List.of(terms), total);
    }

    private static Term t(String id, int sign) { return new Term(id, sign); }

    private static final Definition IND_AS = new Definition(
            Ledger.IND_AS, "Ind AS",
            "Indian Accounting Standards — Schedule III (Division II), Companies Act, 2013",
            "OTHER_EQUITY",
            List.of(
                    new Block("Non-current assets", List.of(
                            ln("PPE", "Property, plant and equipment"),
                            ln("INTANG", "Other intangible assets"),
                            ln("INTANG_UD", "Intangible assets under development"),
                            ln("NC_INV", "Non-current investments"))),
                    new Block("Current assets", List.of(
                            ln("INVENTORIES", "Inventories"),
                            ln("TRADE_REC", "Trade receivables"),
                            ln("CASH", "Cash and cash equivalents"),
                            ln("OTHER_BANK", "Bank balances other than cash and cash equivalents"),
                            ln("OTHER_CA", "Other current assets")))),
            List.of(
                    new Block("Equity", List.of(
                            ln("EQ_SHARE_CAP", "Equity share capital"),
                            ln("OTHER_EQUITY", "Other equity"))),
                    new Block("Non-current liabilities", List.of(ln("LT_BORR", "Borrowings"))),
                    new Block("Current liabilities", List.of(
                            ln("ST_BORR", "Borrowings"),
                            ln("TRADE_PAY", "Trade payables"),
                            ln("OTHER_CL", "Other current liabilities"),
                            ln("PROV_CL", "Provisions"),
                            ln("CUR_TAX_LIAB", "Current tax liabilities (net)")))),
            List.of(
                    h("Income"),
                    l("REV_OPS", "Revenue from operations"),
                    l("OTHER_INCOME", "Other income"),
                    c("TOTAL_INCOME", "Total income", false, t("REV_OPS", 1), t("OTHER_INCOME", 1)),
                    h("Expenses"),
                    l("COGM", "Cost of materials consumed / purchases"),
                    l("CHG_INV", "Changes in inventories"),
                    l("EMP_BEN", "Employee benefits expense"),
                    l("FIN_COST", "Finance costs"),
                    l("DEP_AMORT", "Depreciation and amortisation expense"),
                    l("OTHER_EXP", "Other expenses"),
                    c("TOTAL_EXP", "Total expenses", false, t("COGM", 1), t("CHG_INV", 1), t("EMP_BEN", 1),
                            t("FIN_COST", 1), t("DEP_AMORT", 1), t("OTHER_EXP", 1)),
                    c("PBT", "Profit before tax", true, t("TOTAL_INCOME", 1), t("TOTAL_EXP", -1)),
                    h("Tax expense"),
                    l("CUR_TAX", "Current tax"),
                    l("DEF_TAX", "Deferred tax"),
                    c("TOTAL_TAX", "Total tax expense", false, t("CUR_TAX", 1), t("DEF_TAX", 1)),
                    c("PROFIT", "Profit for the year", true, t("PBT", 1), t("TOTAL_TAX", -1))),
            "PROFIT",
            List.of("Indicative Schedule III layout. Other comprehensive income (OCI), cash flow statement, "
                    + "statement of changes in equity and note disclosures are not yet generated."));

    private static final Definition US_GAAP = new Definition(
            Ledger.US_GAAP, "US GAAP",
            "US GAAP — classified balance sheet and functional income statement (ASC 210 / ASC 220)",
            "G_RE",
            List.of(
                    new Block("Current assets", List.of(
                            ln("G_CASH", "Cash and cash equivalents"),
                            ln("G_AR", "Accounts receivable, net"),
                            ln("G_INV", "Inventories"),
                            ln("G_OTHER_CA", "Prepaid expenses and other current assets"))),
                    new Block("Non-current assets", List.of(
                            ln("G_PPE", "Property and equipment, net"),
                            ln("G_INTANG", "Intangible assets, net"),
                            ln("G_OTHER_NCA", "Other non-current assets")))),
            List.of(
                    new Block("Current liabilities", List.of(
                            ln("G_AP", "Accounts payable"),
                            ln("G_ACCRUED", "Accrued and other current liabilities"),
                            ln("G_STD", "Short-term debt"))),
                    new Block("Non-current liabilities", List.of(ln("G_LTD", "Long-term debt"))),
                    new Block("Stockholders' equity", List.of(
                            ln("G_COMMON", "Common stock"),
                            ln("G_APIC", "Additional paid-in capital"),
                            ln("G_RE", "Retained earnings")))),
            List.of(
                    l("G_REV", "Net revenue"),
                    l("G_COGS", "Cost of revenue"),
                    c("GROSS", "Gross profit", true, t("G_REV", 1), t("G_COGS", -1)),
                    h("Operating expenses"),
                    l("G_SGA", "Selling, general and administrative"),
                    l("G_RD", "Research and development"),
                    l("G_DA", "Depreciation and amortization"),
                    c("OPEX", "Total operating expenses", false, t("G_SGA", 1), t("G_RD", 1), t("G_DA", 1)),
                    c("OPINC", "Income from operations", true, t("GROSS", 1), t("OPEX", -1)),
                    l("G_INT_EXP", "Interest expense"),
                    l("G_OTHER_INC", "Other income, net"),
                    c("PBT", "Income before income taxes", true,
                            t("OPINC", 1), t("G_INT_EXP", -1), t("G_OTHER_INC", 1)),
                    l("G_TAX", "Provision for income taxes"),
                    c("NET", "Net income", true, t("PBT", 1), t("G_TAX", -1))),
            "NET",
            List.of("Indicative US GAAP presentation. Comprehensive income, cash flows, statement of "
                    + "stockholders’ equity and footnote disclosures are not yet generated."));

    private static final Map<Ledger, Definition> ALL = Map.of(Ledger.IND_AS, IND_AS, Ledger.US_GAAP, US_GAAP);

    public static Definition of(Ledger ledger) { return ALL.get(ledger); }

    public static boolean hasLine(Ledger ledger, String key) { return sideOf(ledger, key) != null; }

    /** Which statement area a line key belongs to, or null if the key does not exist. */
    public static Side sideOf(Ledger ledger, String key) {
        if (key == null) return null;
        Definition d = of(ledger);
        if (d.assets().stream().anyMatch(b -> b.lines().stream().anyMatch(x -> x.key().equals(key)))) return Side.ASSET;
        if (d.equityLiab().stream().anyMatch(b -> b.lines().stream().anyMatch(x -> x.key().equals(key)))) return Side.EQLIAB;
        if (d.incomeStatement().stream().anyMatch(r -> r.t().equals("l") && r.key().equals(key))) {
            return INCOME_KEYS.contains(key) ? Side.INCOME : Side.EXPENSE;
        }
        return null;
    }

    public static Side requiredSide(AccountType type) {
        return switch (type) {
            case ASSET -> Side.ASSET;
            case LIABILITY, EQUITY -> Side.EQLIAB;
            case INCOME -> Side.INCOME;
            case EXPENSE -> Side.EXPENSE;
        };
    }

    public static boolean keyMatchesType(Ledger ledger, String key, AccountType type) {
        return sideOf(ledger, key) == requiredSide(type);
    }
}
