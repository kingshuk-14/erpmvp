package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiW3Currency;
import com.alphaxine.alphavyne.fi.api.FiW3Ledgers;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;

/** Gap wave 3 ledger, currency and splitting switches. All default off. */
final class FiW3LedgerConfig {
    private FiW3LedgerConfig() {}

    static List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(FiW3Ledgers.CFG_NONLEADING, ValueType.BOOLEAN, "Non-leading ledgers (FI-039/040/041): entries can be posted, mirrored and adjusted in a configured non-leading ledger. The leading ledger and its hash chain are never changed. Off (default): refused.", false),
                new ConfigKeySpec(FiW3Currency.CFG_TRANSLATION, ValueType.BOOLEAN, "Currency translation report (FI-142): the translated trial balance with the cumulative translation adjustment. Off (default): refused. Nothing is posted.", false),
                new ConfigKeySpec(FiW3Currency.CFG_CLOSING_TYPE, ValueType.STRING, "Exchange-rate type for assets and liabilities in the translation report (a rate type of the master data). Unset: the report is refused.", ""),
                new ConfigKeySpec(FiW3Currency.CFG_AVERAGE_TYPE, ValueType.STRING, "Exchange-rate type for income and expense in the translation report. Unset: refused.", ""),
                new ConfigKeySpec(FiW3Currency.CFG_HISTORICAL_TYPE, ValueType.STRING, "Exchange-rate type for equity in the translation report. Unset: refused.", ""),
                new ConfigKeySpec(FiW3Ledgers.CFG_ZERO_BALANCE, ValueType.BOOLEAN, "Zero balancing by profit centre and segment (FI-008, approval A-1313): a document whose lines carry different profit centres or segments is balanced per profit centre and segment by lines on the clearing account. Needs fi.ledger.dimensions.enabled. Off (default): nothing is added.", false),
                new ConfigKeySpec(FiW3Ledgers.CFG_ZERO_BALANCE_ACCOUNT, ValueType.STRING, "The balance sheet account that takes the balancing lines of zero balancing (6 digits, not a reconciliation account). Unset: a document that needs balancing is refused.", ""));
    }
}
