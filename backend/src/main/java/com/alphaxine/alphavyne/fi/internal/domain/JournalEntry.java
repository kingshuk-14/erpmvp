package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** {@code seq}, {@code number} and the hash chain are per company code. hashVersion 1 = Phase-0 encoding, 2 = multi-currency encoding, 3 = version 2 plus the ledger dimensions of every line (A-1300). */
public record JournalEntry(
        String companyCode,
        long seq,
        String number,
        LocalDate date,
        String periodId,
        int fy,
        EntryType type,
        EntryScope scope,
        String narration,
        String reference,
        String localCurrency,
        String groupCurrency,
        List<JournalLine> lines,
        String postedBy,
        Instant postedAt,
        String reversalOf,
        String prevHash,
        String hash,
        int hashVersion) {

    public long totalDebit() { return lines.stream().mapToLong(JournalLine::debit).sum(); }

    public long totalCredit() { return lines.stream().mapToLong(JournalLine::credit).sum(); }

    public long totalGroupDebit() { return lines.stream().mapToLong(JournalLine::groupDebit).sum(); }

    public long totalGroupCredit() { return lines.stream().mapToLong(JournalLine::groupCredit).sum(); }
}
