package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiW3Bank;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;

/** Gap wave 3 bank and payment switches. All default off. */
final class FiW3BankConfig {
    private FiW3BankConfig() {}

    static List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(FiW3Bank.CFG_VIRTUAL, ValueType.BOOLEAN, "Virtual accounts (FI-090): credits on a bank statement are matched to customers by virtual account and draft receipts created. Nothing is posted. Off (default): refused.", false),
                new ConfigKeySpec(FiW3Bank.CFG_PAYFILE, ValueType.BOOLEAN, "Bank payment files (FI-063): the payment file of a posted payment run can be generated from a configured format. File only, no connection to the bank. Off (default): refused.", false));
    }
}
