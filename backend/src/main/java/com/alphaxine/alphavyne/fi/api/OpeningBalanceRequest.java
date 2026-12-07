package com.alphaxine.alphavyne.fi.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * An opening-balance posting for data migration (see {@link PostingApi#postOpening}). Amounts are minor units of each line's currency (the company's local
 * currency when {@code currency} is empty); the document must balance in local currency.
 *
 * @param sourceModule lower-case module issuing it (the module that may later reverse it); @param sourceType capitals, e.g. OPENING_BALANCE;
 *                     @param sourceId  unique per document so that it is posted at most once
 */
public record OpeningBalanceRequest(String companyCode, LocalDate postingDate, String sourceModule, String sourceType, String sourceId, String narration, String reference,
                                    List<Line> lines, String postedBy) {
    /** Exactly one of debit / credit is positive. {@code partnerId} is required on AP / AR reconciliation accounts. {@code rate} is optional (transaction to local). */
    public record Line(String account, long debit, long credit, String currency, BigDecimal rate, String memo, String partnerId) {}
}
