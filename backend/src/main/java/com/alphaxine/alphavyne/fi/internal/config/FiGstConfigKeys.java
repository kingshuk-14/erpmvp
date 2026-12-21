package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration keys of the GST determination (A-1303). The switch is off, nothing is signed and every value is empty by default: no statutory content ships. */
@Component
public class FiGstConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(FiGst.CFG_ENABLED, ValueType.BOOLEAN, "GST determination (A-1303), per company code or for all: when on, sales and vendor invoices get place of supply, tax lines, reverse charge and credit status from the loaded GST configuration (states, registrations, party data, HSN/SAC, rate rules, place-of-supply, reverse-charge and credit rules). Refused (fail closed) until tax.rules_signed, tax.rules_signed_by and tax.rules_signed_on are set. Off by default: documents, ledger and printed invoice are identical to before.", false),
                new ConfigKeySpec(FiGst.CFG_SIGNED, ValueType.BOOLEAN, "GST rules signed off by the tax adviser (A-1303): must be true, with the adviser name and date below, before the determination works. Set it only after the adviser has reviewed the loaded rules.", false),
                new ConfigKeySpec(FiGst.CFG_SIGNED_BY, ValueType.STRING, "Name of the tax adviser who signed the loaded GST rules (required with tax.rules_signed).", ""),
                new ConfigKeySpec(FiGst.CFG_SIGNED_ON, ValueType.STRING, "Date (YYYY-MM-DD) of the tax adviser's sign-off (required with tax.rules_signed; not in the future).", ""),
                new ConfigKeySpec(FiGst.CFG_ROUND_SCOPE, ValueType.STRING, "GST rounding scope: DOCUMENT (each tax component is rounded once on the document total and spread over the lines) or LINE (each line component is rounded). The rounding mode is fi.tax.rounding. Empty = DOCUMENT.", ""),
                new ConfigKeySpec(FiGst.CFG_ROUND_UNIT, ValueType.NUMBER, "GST rounding unit in minor units: tax is rounded to a multiple of this (1 = the smallest unit; 100 = whole major units for a two-decimal currency). Set by the tax adviser.", 1L),
                new ConfigKeySpec(FiGst.CFG_ITC_DEFAULT, ValueType.STRING, "Input tax credit status when no credit rule matches a purchase line: ELIGIBLE, INELIGIBLE or BLOCKED. Empty (default) = the vendor invoice is refused, so nothing is claimed by accident.", ""));
    }
}
