package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration keys of the wave A2 ledger dimensions (A-1300). The switch defaults to OFF and every value to empty: with the defaults the ledger is byte-identical to before. */
@Component
public class FiLedgerDimConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(FiLedgerDims.CFG_ENABLED, ValueType.BOOLEAN, "Ledger dimensions (A-1300), per company code or for all: when on, every journal line may carry a cost centre, profit centre, segment, project and WBS element; they are derived from the account, cost centre, WBS element and project defaults, checked against their masters and the Controlling period lock, and controlled per account (rules). An entry with at least one dimension is hashed with hash version 3. Off by default: dimensions are ignored, nothing is validated, and the ledger, its hash chain and its balances are identical to the ledger without the feature. Turning it off later does not touch the entries already posted with dimensions.", false),
                new ConfigKeySpec(FiLedgerDims.CFG_DEFAULT_PC, ValueType.STRING, "Ledger dimensions: the profit centre a line gets when it names none and none can be derived from its cost centre or project (the dummy profit centre of the company). Empty (default) = none; a line without one is refused only where the account requires a profit centre.", ""),
                new ConfigKeySpec(FiLedgerDims.CFG_DEFAULT_SEGMENT, ValueType.STRING, "Ledger dimensions: the segment a line gets when none can be derived from its profit centre. Empty (default) = none.", ""),
                new ConfigKeySpec(FiLedgerDims.CFG_REQUIRED_EXPENSE, ValueType.STRING, "Ledger dimensions: dimensions required on every expense account that has no rule of its own, comma separated from costCentre, profitCentre, segment, project, wbs (for example costCentre,profitCentre). Empty (default) = none required.", ""),
                new ConfigKeySpec(FiLedgerDims.CFG_REQUIRED_INCOME, ValueType.STRING, "Ledger dimensions: dimensions required on every income account that has no rule of its own, comma separated (for example profitCentre,segment). Empty (default) = none required.", ""),
                new ConfigKeySpec(FiLedgerDims.CFG_PRACTICE, ValueType.STRING, "Ledger dimensions: which dimension the practice (delivery unit) P&L report groups by, profitCentre or segment. Empty (default) = profitCentre.", ""),
                new ConfigKeySpec(FiLedgerDims.CFG_CHECK_PERIOD_LOCK, ValueType.BOOLEAN, "Ledger dimensions: refuse a posting that carries a cost centre, project or WBS element in a period Controlling has locked (co.period.lock_enabled and a PERIOD_LOCK row), so the ledger and Controlling cannot drift apart. Off by default.", false));
    }
}
