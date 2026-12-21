package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Cash commitments that are not yet open items (FI-011): documents another module holds that will become a payable or receivable, for the cash forecast of the treasury page. Finance asks,
 * modules answer with their open commitments in the COMPANY currency; Finance adds the payment terms and decides the week. Read-only: an implementation posts nothing.
 */
public interface CashCommitments {
    /** @param direction IN (expected receipt) or OUT (expected payment); @param expected the date the commitment becomes an invoice (delivery date, else order date); the payment term is added by Finance */
    record Commitment(String source, String reference, String partner, LocalDate expected, long amountMinor, String direction) {}

    String name();

    List<Commitment> open(String companyCode, LocalDate asOf);
}
