package com.alphaxine.alphavyne.fi.internal.domain;

import java.math.BigDecimal;

/**
 * Amounts are integer minor units. {@code debit}/{@code credit} are the LOCAL (ledger) currency amounts and are what the
 * double-entry rule applies to; txn* are in the transaction currency; group* in the group currency. Exactly one side is non-zero.
 */
public record JournalLine(String account, long debit, long credit, String memo, String currency, long txnDebit, long txnCredit,
                          BigDecimal rate, long groupDebit, long groupCredit, String partner) {

    /** A local-currency line (transaction = local = group currency, rate 1) - the Phase-0 shape. */
    public static JournalLine local(String account, long debit, long credit, String memo, String currency) {
        return new JournalLine(account, debit, credit, memo, currency, debit, credit, BigDecimal.ONE, debit, credit, null);
    }
}
