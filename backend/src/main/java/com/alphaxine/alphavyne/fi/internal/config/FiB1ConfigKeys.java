package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B1 Finance switches and values. Every control is off by default; no number ships (limits are company data, the default limit 0 = none). */
@Component
public class FiB1ConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(FiB1.CFG_PERIOD_RULES, ValueType.BOOLEAN, "Posting window per account type (FI-005), per company code or for all: when on, a line posts only inside the window of its account type or sub-ledger type (reference kind POSTING_PERIOD_RULE), in addition to the fiscal period being open. Off by default.", false),
                new ConfigKeySpec(FiB1.CFG_RECON_BLOCK, ValueType.BOOLEAN, "Reconciliation accounts (FI-014): when on, a manual journal cannot post to an account listed in RECON_ACCOUNT (assets, inventory). Off by default.", false),
                new ConfigKeySpec(FiB1.CFG_LIMITS, ValueType.BOOLEAN, "Posting limits of manual entries (FI-145): when on, POSTING_LIMIT records cap the amount a user may post to an account range. Off by default.", false),
                new ConfigKeySpec(FiB1.CFG_LIMIT_DEFAULT, ValueType.NUMBER, "Posting limits: the largest debit total (local minor units) of a manual entry that no user-specific limit names. 0 = none. NOT set by the product.", 0L),
                new ConfigKeySpec(FiB1.CFG_FIELD_STATUS, ValueType.BOOLEAN, "Field status per account (FI-006): when on, FIELD_STATUS records make the memo, business partner and reference of manual entries required or forbidden per account. Off by default.", false));
    }
}
