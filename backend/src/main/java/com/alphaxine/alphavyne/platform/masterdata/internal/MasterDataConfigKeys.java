package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Settings of the tax-ID check (WP-10, A-15). The master switch is off, so a fresh system behaves exactly as before; the blocking switch defaults to on as in the Wave 8 spec flag table, but only matters once the check is enabled. The lists are data a tax adviser can correct without a release. */
@Component
public class MasterDataConfigKeys implements ConfigKeyProvider {
    public static final String VALIDATION_ENABLED = "a15.validation.enabled", VALIDATION_BLOCKING = "a15.validation.blocking",
            STATE_CODES = "a15.gstin.state_codes", PAN_HOLDER_LETTERS = "a15.pan.holder_letters",
            CHANGE_APPROVAL = "masterdata.change_approval.enabled", DUPLICATE_MODE = "masterdata.duplicates.mode";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(VALIDATION_ENABLED, ValueType.BOOLEAN, "Tax-ID check: check the GSTIN or PAN typed on a business partner and show what is wrong (off: nothing is checked)", false),
                new ConfigKeySpec(VALIDATION_BLOCKING, ValueType.BOOLEAN, "Tax-ID check: refuse a NEW or CHANGED tax ID that fails the check (off: only warn). Records saved before are only ever warned about. Only matters when the check is enabled", true),
                new ConfigKeySpec(STATE_CODES, ValueType.STRING_LIST, "Tax-ID check: the two-digit state codes a GSTIN may start with (confirmed by the Tax Adviser SME 2026-12-08)",
                        List.of("01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "97", "99")),
                new ConfigKeySpec(PAN_HOLDER_LETTERS, ValueType.STRING_LIST, "Tax-ID check: the letters allowed as 4th character of a PAN (holder type) (confirmed by the Tax Adviser SME 2026-12-08)",
                        List.of("A", "B", "C", "F", "G", "H", "J", "K", "L", "P", "T")),
                new ConfigKeySpec(CHANGE_APPROVAL, ValueType.BOOLEAN, "Four-eyes for business partners (PLATFORM-138): a change is a request that a second person with masterdata.change.approve applies; the direct change is refused. Off = changes apply at once. Creating a partner is not gated", false),
                new ConfigKeySpec(DUPLICATE_MODE, ValueType.STRING, "Duplicate business partners (PLATFORM-137): off (default), warn (the audit trail records it) or block (a new partner with the same tax ID, or the same name in the same country, is refused)", "off"));
    }
}
