package com.alphaxine.alphavyne.fi.internal.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * An entry as submitted for posting. Amounts may be null (treated as zero) so the validator can report them.
 * Line amounts are in the line's TRANSACTION currency (the company's local currency when {@code currency} is null).
 */
public record Draft(
        String companyCode,
        LocalDate date,
        EntryType type,
        EntryScope scope,
        String narration,
        String reference,
        List<DraftLine> lines,
        String reversalOf) {

    /** @param rate optional txn-to-local rate; when null the rate table decides. @param partner business partner on sub-ledger lines. */
    public record DraftLine(String account, Long debit, Long credit, String memo, String currency, BigDecimal rate, String partner) {
        public DraftLine(String account, Long debit, Long credit, String memo) { this(account, debit, credit, memo, null, null, null); }

        public DraftLine withPartner(String p) { return new DraftLine(account, debit, credit, memo, currency, rate, p); }

        public long debitOrZero() { return debit == null ? 0 : debit; }
        public long creditOrZero() { return credit == null ? 0 : credit; }
    }
}
