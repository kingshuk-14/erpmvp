package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.api.FiW3Bank;
import com.alphaxine.alphavyne.fi.api.FiW3Currency;
import com.alphaxine.alphavyne.fi.api.FiW3Group;
import com.alphaxine.alphavyne.fi.api.FiW3Ledgers;
import com.alphaxine.alphavyne.fi.api.FiW3Report;
import com.alphaxine.alphavyne.fi.api.FiW3Statutory;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave 3 Finance reference data (assets, leases, ledgers). Nothing ships: these load the customer's own configuration. */
public final class FiW3Importers {
    private FiW3Importers() {}

    @Component public static class DepAreas extends RefKindImporter { public DepAreas(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Assets.DEP_AREA), "FI_DEP_AREA", "Depreciation areas", 1916); } }

    @Component public static class DepMethods extends RefKindImporter { public DepMethods(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Assets.DEP_METHOD), "FI_DEP_METHOD", "Depreciation methods", 1917); } }

    @Component public static class DepRules extends RefKindImporter { public DepRules(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Assets.DEP_RULE), "FI_DEP_RULE", "Depreciation rules per area and asset class", 1918); } }

    @Component public static class AssetAreaValues extends RefKindImporter { public AssetAreaValues(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Assets.ASSET_AREA), "FI_ASSET_AREA", "Opening values of assets per depreciation area", 1919); } }

    @Component public static class TaxBlocks extends RefKindImporter { public TaxBlocks(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Assets.TAX_BLOCK), "FI_TAX_BLOCK", "Income-tax blocks", 1920); } }

    @Component public static class TaxBlockYears extends RefKindImporter { public TaxBlockYears(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Assets.TAX_BLOCK_YEAR), "FI_TAX_BLOCK_YEAR", "Opening written-down values of tax blocks", 1921); } }

    @Component public static class LeaseRates extends RefKindImporter { public LeaseRates(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Assets.LEASE_RATE), "FI_LEASE_RATE", "Lease discount rates", 1922); } }

    @Component public static class Principles extends RefKindImporter { public Principles(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Ledgers.PRINCIPLE), "FI_ACCOUNTING_PRINCIPLE", "Accounting principles", 1923); } }

    @Component public static class Ledgers extends RefKindImporter { public Ledgers(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Ledgers.LEDGER), "FI_LEDGER", "Ledgers", 1924); } }

    @Component public static class LedgerGroups extends RefKindImporter { public LedgerGroups(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Ledgers.LEDGER_GROUP), "FI_LEDGER_GROUP", "Ledger groups", 1925); } }

    @Component public static class PayFileFormats extends RefKindImporter { public PayFileFormats(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Bank.FORMAT), "FI_PAYFILE_FORMAT", "Bank payment file formats", 1926); } }

    @Component public static class StatRules extends RefKindImporter { public StatRules(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Statutory.RULE), "FI_STAT_RULE", "Statutory working rules", 1927); } }

    @Component public static class AccountCurrencies extends RefKindImporter { public AccountCurrencies(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Currency.ACCOUNT_CURRENCY), "FI_ACCOUNT_CURRENCY", "Account currency settings", 1928); } }
    @Component public static class ElimRules extends RefKindImporter { public ElimRules(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Group.ELIM_RULE), "FI_ELIM_RULE", "Consolidation rules", 1929); } }
    @Component public static class IcClearing extends RefKindImporter { public IcClearing(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Group.IC_CLEARING), "FI_IC_CLEARING", "Intercompany clearing accounts", 1930); } }
    @Component public static class Registers extends RefKindImporter { public Registers(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Report.REGISTER), "FI_REGISTER", "Registers and clause-wise extracts", 1931); } }
    @Component public static class EquityComponents extends RefKindImporter { public EquityComponents(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Report.EQUITY_COMPONENT), "FI_EQUITY_COMPONENT", "Equity statement components", 1932); } }
    @Component public static class Tds26as extends RefKindImporter { public Tds26as(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Report.AS26), "FI_TDS_26AS", "Form 26AS history", 1933); } }
    @Component public static class GstHistory extends RefKindImporter { public GstHistory(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Report.GST_HISTORY), "FI_GST_HISTORY", "GST return history", 1934); } }
    @Component public static class VirtualAccounts extends RefKindImporter { public VirtualAccounts(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Bank.VIRTUAL_ACCOUNT), "FI_VIRTUAL_ACCOUNT", "Customer virtual accounts", 1935); } }

    @Component public static class MailTemplates extends RefKindImporter { public MailTemplates(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW3Report.MAIL_TEMPLATE), "FI_MAIL_TEMPLATE", "Finance e-mail templates", 1936); } }
}
