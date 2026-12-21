package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiW3Report;
import com.alphaxine.alphavyne.fi.api.FiW3Statutory;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;

/** Gap wave 3 statutory and reporting switches. All default off. */
final class FiW3StatutoryConfig {
    private FiW3StatutoryConfig() {}

    static List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(FiW3Statutory.CFG_ENABLED, ValueType.BOOLEAN, "Statutory workings (FI-127, 126, 167, 070, 129): TCS, GST on advance, interest and late fee, remittance and income-tax workings from the FI_STAT_RULE rows. Nothing is posted or filed. Off (default): refused.", false),
                new ConfigKeySpec(FiW3Statutory.CFG_ALLOW_UNSIGNED, ValueType.BOOLEAN, "Statutory workings: allow a FI_STAT_RULE row that is not signed off by the CA or tax adviser. Keep false outside dev and demo.", false),
                new ConfigKeySpec(FiW3Report.CFG_REPORTS, ValueType.BOOLEAN, "Disclosure reports (FI-134, 165, 166): registers and clause-wise extracts and the statement of changes in equity. Report only. Off (default): refused.", false),
                new ConfigKeySpec(FiW3Report.CFG_MAIL, ValueType.BOOLEAN, "E-mail of Finance documents (FI-153): a person can send a record from a template. Needs the platform mail channel (mail.enabled). Off (default): refused.", false),
                new ConfigKeySpec(FiW3Report.CFG_ARCHIVE, ValueType.BOOLEAN, "Archive manifest (FI-147): manifests of closed fiscal years can be written and checked. Nothing is deleted. Off (default): refused.", false),
                new ConfigKeySpec(FiW3Report.CFG_RETENTION_YEARS, ValueType.NUMBER, "Archive manifest (FI-147): fiscal years that must have ended before their manifest can be written, counted back from the current date. 0 or unset: the year only has to be over. The legal period is the owner's, not the code's.", 0L));
    }
}
