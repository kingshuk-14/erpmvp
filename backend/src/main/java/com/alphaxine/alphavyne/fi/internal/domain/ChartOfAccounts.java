package com.alphaxine.alphavyne.fi.internal.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * Default chart of accounts (6-digit codes). 1=Assets 2=Liabilities 3=Equity 4=Income 5=Expenses.
 * Every postable account carries a reporting-line mapping for each framework.
 */
public final class ChartOfAccounts {
    private ChartOfAccounts() {}

    private static final String[][] GROUPS = {
        {"110000", "Property, plant and equipment"}, {"120000", "Intangible assets"}, {"130000", "Investments"},
        {"140000", "Inventories"}, {"150000", "Trade receivables"}, {"160000", "Cash and bank"},
        {"170000", "Other current assets & tax credits"},
        {"210000", "Borrowings"}, {"220000", "Trade payables"}, {"230000", "Statutory & other current liabilities"},
        {"240000", "Provisions"}, {"250000", "Current tax"},
        {"310000", "Share capital"}, {"320000", "Reserves and surplus"},
        {"410000", "Revenue from operations"}, {"420000", "Other income"},
        {"510000", "Cost of goods / purchases"}, {"520000", "Employee costs"}, {"530000", "Finance costs"},
        {"540000", "Depreciation and amortisation"}, {"550000", "Operating and administrative expenses"},
        {"560000", "Tax expense"},
    };

    // { code, name, Ind AS line, US GAAP line [, reconciliation type AR|AP] }
    private static final String[][] ACCOUNTS = {
        {"110100", "Plant and machinery", "PPE", "G_PPE"},
        {"110200", "Buildings", "PPE", "G_PPE"},
        {"110300", "Furniture and fixtures", "PPE", "G_PPE"},
        {"110400", "Computers and IT equipment", "PPE", "G_PPE"},
        {"110900", "Accumulated depreciation (contra)", "PPE", "G_PPE"},
        {"120100", "Software and licences", "INTANG", "G_INTANG"},
        {"120200", "Intangible assets under development", "INTANG_UD", "G_INTANG"},
        {"130100", "Long-term investments", "NC_INV", "G_OTHER_NCA"},
        {"140100", "Raw materials and components", "INVENTORIES", "G_INV"},
        {"140200", "Finished goods", "INVENTORIES", "G_INV"},
        {"140300", "Work in progress", "INVENTORIES", "G_INV"},
        {"150100", "Trade receivables (customer reconciliation account)", "TRADE_REC", "G_AR", "AR"},
        {"150300", "Retention receivable (project retention held by the customer, due on release)", "OTHER_CA", "G_OTHER_CA"},
        {"160100", "Cash in hand", "CASH", "G_CASH"},
        {"160200", "Bank – current account", "CASH", "G_CASH"},
        {"160300", "Fixed deposits (maturity > 3 months)", "OTHER_BANK", "G_OTHER_CA"},
        {"170100", "Input CGST", "OTHER_CA", "G_OTHER_CA"},
        {"170200", "Input SGST / UTGST", "OTHER_CA", "G_OTHER_CA"},
        {"170300", "Input IGST", "OTHER_CA", "G_OTHER_CA"},
        {"170400", "Advances to suppliers and prepaid expenses", "OTHER_CA", "G_OTHER_CA"},
        {"170500", "TDS / TCS receivable", "OTHER_CA", "G_OTHER_CA"},
        {"170600", "Unrealised FX valuation adjustment - receivables", "OTHER_CA", "G_OTHER_CA"},
        {"210100", "Long-term borrowings", "LT_BORR", "G_LTD"},
        {"210200", "Short-term borrowings", "ST_BORR", "G_STD"},
        {"220100", "Trade payables (vendor reconciliation account)", "TRADE_PAY", "G_AP", "AP"},
        {"230100", "Output CGST", "OTHER_CL", "G_ACCRUED"},
        {"230200", "Output SGST / UTGST", "OTHER_CL", "G_ACCRUED"},
        {"230300", "Output IGST", "OTHER_CL", "G_ACCRUED"},
        {"230400", "TDS payable", "OTHER_CL", "G_ACCRUED"},
        {"230500", "Salaries and wages payable", "OTHER_CL", "G_ACCRUED"},
        {"230600", "GR/IR clearing (goods and services received, not invoiced)", "OTHER_CL", "G_ACCRUED"},
        {"230700", "Unrealised FX valuation adjustment - payables", "OTHER_CL", "G_ACCRUED"},
        {"230800", "Asset acquisition clearing", "OTHER_CL", "G_ACCRUED"},
        {"240100", "Provision for expenses", "PROV_CL", "G_ACCRUED"},
        {"250100", "Provision for income tax", "CUR_TAX_LIAB", "G_ACCRUED"},
        {"310100", "Equity share capital", "EQ_SHARE_CAP", "G_COMMON"},
        {"320100", "Securities premium", "OTHER_EQUITY", "G_APIC"},
        {"320200", "Retained earnings", "OTHER_EQUITY", "G_RE"},
        {"320300", "Revaluation reserve", "OTHER_EQUITY", "G_APIC"},
        {"410100", "Sale of products", "REV_OPS", "G_REV"},
        {"410200", "Sale of services", "REV_OPS", "G_REV"},
        {"420100", "Interest income", "OTHER_INCOME", "G_OTHER_INC"},
        {"420200", "Other non-operating income", "OTHER_INCOME", "G_OTHER_INC"},
        {"420300", "Unrealised foreign-exchange gain", "OTHER_INCOME", "G_OTHER_INC"},
        {"420400", "Gain on disposal of fixed assets", "OTHER_INCOME", "G_OTHER_INC"},
        {"420500", "Realised foreign-exchange gain", "OTHER_INCOME", "G_OTHER_INC"},
        {"510100", "Purchases of materials", "COGM", "G_COGS"},
        {"510200", "Freight inward and direct costs", "COGM", "G_COGS"},
        {"510300", "Changes in inventories", "CHG_INV", "G_COGS"},
        {"510400", "Production cost clearing", "COGM", "G_COGS"},
        {"510500", "Purchase price variance", "COGM", "G_COGS"},
        {"510600", "Material consumption (issues to cost objects)", "COGM", "G_COGS"},
        {"510700", "Cost of goods sold", "COGM", "G_COGS"},
        {"510800", "Inventory differences", "COGM", "G_COGS"},
        {"510900", "Production variances", "COGM", "G_COGS"},
        {"520100", "Salaries and wages", "EMP_BEN", "G_SGA"},
        {"520200", "Contribution to PF, ESI and other funds", "EMP_BEN", "G_SGA"},
        {"530100", "Interest on borrowings", "FIN_COST", "G_INT_EXP"},
        {"540100", "Depreciation", "DEP_AMORT", "G_DA"},
        {"540200", "Amortisation of intangibles", "DEP_AMORT", "G_DA"},
        {"550100", "Rent", "OTHER_EXP", "G_SGA"},
        {"550200", "Utilities (power, fuel)", "OTHER_EXP", "G_SGA"},
        {"550300", "Research and development", "OTHER_EXP", "G_RD"},
        {"550400", "Subcontractor and professional charges", "OTHER_EXP", "G_SGA"},
        {"550500", "Travel and conveyance", "OTHER_EXP", "G_SGA"},
        {"550600", "Unrealised foreign-exchange loss", "OTHER_EXP", "G_SGA"},
        {"550700", "Loss on disposal of fixed assets", "OTHER_EXP", "G_SGA"},
        {"550800", "TDS written off (miscellaneous expenses written off)", "OTHER_EXP", "G_SGA"},   // A-724: the TDS write-off expense; the starter chart's revaluation loss moved to 551000
        {"551100", "Bank charges", "OTHER_EXP", "G_SGA"},
        {"551000", "Loss on revaluation of fixed assets", "OTHER_EXP", "G_SGA"},
        {"550900", "Realised foreign-exchange loss", "OTHER_EXP", "G_SGA"},
        {"560100", "Current tax", "CUR_TAX", "G_TAX"},
        {"560200", "Deferred tax", "DEF_TAX", "G_TAX"},
    };

    public static String groupCodeOf(String code) { return code.substring(0, 2) + "0000"; }

    public static List<Account> defaults() {
        List<Account> out = new ArrayList<>();
        for (String[] g : GROUPS) {
            out.add(new Account(g[0], g[1], AccountType.ofCode(g[0]), true, null, true, null, null, null));
        }
        for (String[] a : ACCOUNTS) {
            out.add(new Account(a[0], a[1], AccountType.ofCode(a[0]), false, groupCodeOf(a[0]), true, a[2], a[3], a.length > 4 ? a[4] : null));
        }
        return out;
    }
}
