package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B2 Finance switches. All off (or 0 = not set) by default; no number ships. */
@Component
public class FiB2ConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(FiB2.CFG_BUDGET, ValueType.BOOLEAN, "G/L budget (FI-136): GL_BUDGET records are read by the budget against actual report. Off by default: the report then shows actuals only.", false),
                new ConfigKeySpec(FiB2.CFG_CHEQUES, ValueType.BOOLEAN, "Cheque register (FI-098): cheques can be recorded against a cheque lot, voided or marked stale. Posting stays with the payment documents. Off by default.", false),
                new ConfigKeySpec(FiB2.CFG_TEMPLATES, ValueType.BOOLEAN, "Journal templates (FI-032): journal templates can be created and used to fill a journal. Off by default.", false),
                new ConfigKeySpec(FiB2.CFG_REGROUP_CURRENT_DAYS, ValueType.NUMBER, "Regrouping of receivables and payables (FI-046): items due later than this many days after the key date are shown as non-current. NOT set by the product: 0 = no split; the period is the chartered accountant's rule (A-1420).", 0L));
    }
}
