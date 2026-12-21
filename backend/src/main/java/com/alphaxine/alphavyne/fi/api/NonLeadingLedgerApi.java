package com.alphaxine.alphavyne.fi.api;

import java.util.List;

/**
 * Posting into a non-leading ledger (FI-039, parallel accounting). The lines are the ones the leading ledger would get for the same request (same event, same account determination), written ONLY to the named
 * non-leading ledger; the leading ledger, its hash chain and its sub-ledgers are not touched. Fails closed: an unknown, inactive or leading ledger, a closed period or an unmapped key refuses the call.
 */
public interface NonLeadingLedgerApi {
    record Result(String ledger, String documentNumber, int lines, long totalDebit) {}

    /** True when {@code ledger} is an active non-leading ledger of the company. */
    boolean isNonLeading(String companyCode, String ledger);

    /** Posts the request's lines to the ledger (idempotent on ledger + sourceType + sourceId + event). */
    Result post(String ledger, PostingRequest request);

    /** The ledgers of a ledger group (a group of one is a single ledger); empty when the group is unknown. */
    List<String> ledgersOfGroup(String companyCode, String group);
}
