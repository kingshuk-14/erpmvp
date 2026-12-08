package com.alphaxine.alphavyne.fi.internal.store;

import java.util.List;
import java.util.Optional;

/** Persistence port of the TDS threshold counter (table fi.tds_position). All methods run in the caller's transaction. */
public interface TdsPositionStore {
    /** @param ytdBaseMinor payments (deduction bases) credited so far in the tax year; @param certBaseMinor part of that base that a certificate covered */
    record Row(String companyCode, String party, String direction, String code, String taxYear, long ytdBaseMinor, long ytdDeductedMinor, long certBaseMinor, long version) {}

    /**
     * Creates the counter row if it does not exist (zeros) and returns it LOCKED for the rest of the transaction (SELECT ... FOR UPDATE). A second transaction asking for the same key
     * waits here until the first commits or rolls back, then sees its totals. This is what makes the threshold decision safe under concurrent receipts.
     */
    Row lock(String companyCode, String party, String direction, String code, String taxYear);

    /** Plain read without a lock (previews and reports only; never decide a deduction from it). */
    Optional<Row> find(String companyCode, String party, String direction, String code, String taxYear);

    /** Adds (or, with negative deltas, takes back) amounts with one atomic UPDATE; the row must exist. Returns false if it does not. */
    boolean add(String companyCode, String party, String direction, String code, String taxYear, long baseDelta, long deductedDelta, long certDelta);

    /** Rows of a company and tax year (party null = all), for reports. */
    List<Row> list(String companyCode, String taxYear, String party);
}
