package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 2 Finance switches. All off by default. */
@Component
public class FiW2ConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(FiW2.CFG_LOW_VALUE_LIMIT, ValueType.NUMBER, "Fixed assets (FI-118): an active asset whose acquisition cost is at most this many minor units is listed as low value (a candidate for write-off). NOT set by the product: 0 = the list is refused. Nothing is written off by it.", 0L),
                new ConfigKeySpec(FiW2.CFG_GRIR_ENABLED, ValueType.BOOLEAN, "GR/IR clearing (FI-045): old GR/IR balances can be cleared by a journal. Off (default): the proposal only.", false),
                new ConfigKeySpec(FiW2.CFG_GRIR_ACCOUNT, ValueType.STRING, "GR/IR clearing (FI-045): the GR/IR clearing G/L account to debit. NOT set by the product: blank = no posting.", ""),
                new ConfigKeySpec(FiW2.CFG_GRIR_OFFSET, ValueType.STRING, "GR/IR clearing (FI-045): the G/L account that takes the cleared difference (for example a purchase price difference or other income). NOT set by the product: blank = no posting.", ""),
                new ConfigKeySpec(FiW2.CFG_GRIR_MIN_AGE, ValueType.NUMBER, "GR/IR clearing (FI-045): a line is proposed when its oldest receipt is at least this many days old. NOT set by the product: 0 = the proposal is refused.", 0L),
                new ConfigKeySpec(FiW2.CFG_ECL_ENABLED, ValueType.BOOLEAN, "Expected credit loss (FI-050): the loss allowance true-up can be posted from the provision matrix (FI_ECL_RATE). Off (default): the report only.", false),
                new ConfigKeySpec(FiW2.CFG_ECL_EXPENSE, ValueType.STRING, "Expected credit loss (FI-050): G/L account of the impairment expense (a postable, non-reconciliation account). NOT set by the product: blank = no posting.", ""),
                new ConfigKeySpec(FiW2.CFG_ECL_ALLOWANCE, ValueType.STRING, "Expected credit loss (FI-050): G/L account of the loss allowance (credit balance; a postable, non-reconciliation account). NOT set by the product: blank = no posting.", ""),
                new ConfigKeySpec(FiW2.CFG_MANUAL_INVOICE, ValueType.BOOLEAN, "Customer invoice without sales order (FI-076): the document can be created and posted. It carries no tax (taxable supplies are invoiced from Sales). Off (default): refused.", false),
                new ConfigKeySpec(FiW2.CFG_OVERDUE_BP, ValueType.NUMBER, "Interest on overdue receivables (FI-088): annual rate in basis points. NOT set by the product: 0 = the computation is refused.", 0L),
                new ConfigKeySpec(FiW2.CFG_OVERDUE_GRACE, ValueType.NUMBER, "Interest on overdue receivables (FI-088): days after the due date before interest runs (default 0).", 0L),
                new ConfigKeySpec(FiW2.CFG_OVERDUE_BASIS, ValueType.NUMBER, "Interest on overdue receivables (FI-088): days in the year for the rate. NOT set by the product: 0 = the computation is refused.", 0L),
                new ConfigKeySpec(FiW2.CFG_PAYMENT_DIFFERENCES, ValueType.BOOLEAN, "Customer receipts (FI-081): the action Apply with a difference clears invoices the customer paid short by a small amount or by a bank charge, writing the difference off. Off (default): a short payment stays open.", false),
                new ConfigKeySpec(FiW2.CFG_DIFFERENCE_TOLERANCE, ValueType.NUMBER, "Customer receipts (FI-081): the most that may be written off as a small difference on one application, minor units. NOT set by the product: 0 = no write-off allowed.", 0L),
                new ConfigKeySpec(FiW2.CFG_BANK_CHARGE_MAX, ValueType.NUMBER, "Customer receipts (FI-081): the most that may be booked as bank charges deducted by the payer on one application, minor units. NOT set by the product: 0 = none allowed.", 0L),
                new ConfigKeySpec(FiW2.CFG_STRUCTURED_IMPORT, ValueType.BOOLEAN, "Bank statements (FI-093): the import accepts an MT940 or CAMT.053 file pasted as the statement text and turns it into statement lines; the opening and closing balance in the file must equal the document's. Off (default): only the bank-neutral CSV is accepted.", false),
                new ConfigKeySpec(FiW2.CFG_POSTING_RULES, ValueType.BOOLEAN, "Bank statements (FI-094): the action Post by rules posts the open statement lines that an active BANK_POSTING_RULE names as journals (bank charge, interest) and marks them matched to the journal. Off (default): such lines are matched or parked by hand, nothing is posted by a statement.", false),
                new ConfigKeySpec(FiW2.CFG_MASS_CHANGE, ValueType.BOOLEAN, "Accounts (FI-020): the mass change of accounts (name, reporting lines, blocked) and the copy of the account assignment of one company code to another are carried out, each account through the normal account maintenance with its checks and audit entry. Off (default): both only show a preview.", false));
    }
}
