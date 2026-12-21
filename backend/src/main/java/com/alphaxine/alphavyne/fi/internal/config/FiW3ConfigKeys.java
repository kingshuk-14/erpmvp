package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 3 Finance switches and policy values. Every switch is off, and every policy value is unset, by default. */
@Component
public class FiW3ConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        List<ConfigKeySpec> k = new ArrayList<>();
        k.add(new ConfigKeySpec(FiW3Assets.CFG_AREAS, ValueType.BOOLEAN, "Depreciation areas (FI-105, FI-106): area runs (DEPAREARUN) compute and move the values of configured areas by their rules. Off (default): refused; the asset depreciation run is unchanged either way.", false));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_AUC, ValueType.BOOLEAN, "Assets under construction (FI-110): AuC documents can book cost line items and settle them to assets. Off (default): refused.", false));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, ValueType.BOOLEAN, "Assets under construction (FI-110, approval A-200): another module (a capex internal order) may book cost to an AuC through fi.api.AucApi. Off (default): refused.", false));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_RETIRE, ValueType.BOOLEAN, "Asset retirement (FI-111): retirement documents (sale, scrap, without revenue, whole or part) can be posted. Off (default): refused; the Dispose action of the asset is unchanged.", false));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_IMPAIR, ValueType.BOOLEAN, "Impairment and revaluation (FI-113): impairment, its reversal and the netted revaluation can be posted. Off (default): refused.", false));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_TAXBLOCK, ValueType.BOOLEAN, "Income-tax block workings (FI-107): the block depreciation can be computed from the configured block rules. Nothing is posted. Off (default): refused.", false));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_LEASE_SHORT_MONTHS, ValueType.NUMBER, "Leases (FI-117): the longest term, in months, of a lease that may be exempted as short-term. The limit is the owner's reading of the standard (approval A-2106): 0 = unset, exemption refused.", 0L));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_LEASE_LOW_VALUE, ValueType.NUMBER, "Leases (FI-117): the highest value of the underlying asset when new, in minor units, of a lease that may be exempted as low-value. 0 = unset, exemption refused.", 0L));
        k.add(new ConfigKeySpec(FiW3Assets.CFG_LEASE, ValueType.BOOLEAN, "Leases (FI-117): lease documents can commence, post payments and be remeasured. Off (default): refused.", false));
        k.addAll(FiW3LedgerConfig.keys());
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiW3Ar.CFG_ADVANCE, ValueType.BOOLEAN, "Customer advances (FI-089): advance receipts posted to their own receivable reconciliation account, with optional tax on the advance, application, tax set-off and refund. Off (default): refused.", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiW3Ar.CFG_NETTING, ValueType.BOOLEAN, "Partner netting (FI-102): the open receivables and payables of a partner that is both customer and vendor are netted against each other. Off (default): refused.", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiW3Ar.CFG_PAYROLL, ValueType.BOOLEAN, "Payroll posting (FI-159): payroll journals by component can be posted. Off (default): refused.", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiW3Currency.CFG_ACCOUNT_CURRENCY, ValueType.BOOLEAN, "Account currency (FI-016): postings that break an account's FI_ACCOUNT_CURRENCY setting are refused. Off (default): nothing is checked.", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiW3Group.CFG_ELIM, ValueType.BOOLEAN, "Consolidation rules (FI-141): income against expense and investment against equity eliminations on top of an intercompany elimination run. Report only. Off (default): refused.", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiW3Group.CFG_CROSS, ValueType.BOOLEAN, "Cross-company journals (FI-010): one document that posts an entry in each of two company codes with intercompany clearing lines. Off (default): refused.", false));
        k.addAll(FiW3BankConfig.keys());
        k.addAll(FiW3StatutoryConfig.keys());
        return k;
    }
}
