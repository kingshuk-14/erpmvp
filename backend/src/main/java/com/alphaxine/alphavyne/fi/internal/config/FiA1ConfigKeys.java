package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration keys of the wave A1 Finance features. Every switch defaults to OFF and every pattern to empty: with the defaults the product behaves exactly as before. */
@Component
public class FiA1ConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(FiA1.CFG_TERMS_MASTER, ValueType.BOOLEAN, "Payment terms master (FI-055), per company code or for all: when on, the payment term assigned to a vendor or customer (Finance data of the partner) decides the due date in the payment run, ageing, dunning and the due schedule; a partner without a term keeps the company-wide days (fi.ap.payment_terms_days / fi.ar.payment_terms_days). Off by default: every due date is the item date plus the company-wide days.", false),
                new ConfigKeySpec(FiA1.CFG_DUNNING_CARRY, ValueType.BOOLEAN, "Dunning (FI-082): remember the level each customer invoice reached when a run is issued and carry on from it: a customer is not notified again at a level already reached, and a higher level waits the days set on the level (minDaysSincePrevious). Off by default: every run proposes the level by days overdue alone.", false),
                new ConfigKeySpec(FiA1.CFG_DUNNING_CUSTOMER_PROC, ValueType.BOOLEAN, "Dunning (FI-074): use the dunning procedure assigned to the customer (Customer Finance data) instead of the procedure chosen on the run; a customer without one uses the run's procedure. Off by default.", false),
                new ConfigKeySpec(FiA1.CFG_DUNNING_INTEREST, ValueType.BOOLEAN, "Dunning (FI-082): compute the interest of a notice from the level's rate (interestBp, which you supply) on the overdue balance and record it on the notice. Nothing is posted. Off by default.", false),
                new ConfigKeySpec(FiA1.CFG_DUNNING_DAY_BASIS, ValueType.NUMBER, "Dunning: days in a year for the simple-interest arithmetic of a notice (an arithmetic convention you can change; not a statutory rule).", 365L),
                new ConfigKeySpec(FiA1.CFG_BANK_REQUIRE_MASTER, ValueType.BOOLEAN, "Bank (FI-092): a bank statement may name only the G/L account of an active bank account of the bank-account master (house bank). Off by default.", false),
                new ConfigKeySpec(FiA1.CFG_IFSC_PATTERN, ValueType.STRING, "Bank (FI-092): regular expression an IFSC must match when a house bank is saved. Empty (default) = no check; no pattern ships with the product.", ""),
                new ConfigKeySpec(FiA1.CFG_BANK_EXTENDED, ValueType.BOOLEAN, "Bank reconciliation (FI-095): besides receipts and payment runs, the automatic match also pairs statement lines with unmatched G/L postings on the bank account, with the opposite line of another own bank account (transfers) and parks lines named by a bank matching rule (payroll batch, charges). Never posts. Off by default.", false),
                new ConfigKeySpec(FiA1.CFG_GSTIN_PATTERN, ValueType.STRING, "Customer data (FI-074): regular expression a customer GSTIN must match. Empty (default) = no check; no pattern ships with the product (approval A-814 keeps the importer-local shape check).", ""),
                new ConfigKeySpec(FiA1.CFG_ACCRUAL_ENGINE, ValueType.BOOLEAN, "Recurring entries and accruals (FI-025, FI-026): honour the schedule (first and last run, interval, per-period amounts) and the calculation methods (percentage of a base account, total spread over periods) of an accrual or recurring template. Off by default: a template is the fixed two-account template posted by every close, and a template that sets an engine field is refused.", false),
                new ConfigKeySpec(FiA1.CFG_CHANGE_CONTROL, ValueType.BOOLEAN, "Master data change control (FI-146): payment terms, vendor and customer Finance data, house banks and bank accounts can be changed only through a master data change request that a second person applies. Off by default.", false));
    }
}
