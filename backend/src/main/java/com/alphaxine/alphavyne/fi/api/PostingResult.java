package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/** The FI document that was posted. Amounts: debit / credit in local currency minor units; txn* in the transaction currency. */
public record PostingResult(String companyCode, String documentNumber, long sequence, String documentType, String documentId,
                            LocalDate postingDate, String localCurrency, List<Line> lines, String trace) {
    public record Line(String account, String accountName, long debit, long credit, String currency, long txnDebit, long txnCredit,
                       String partnerId) {}
}
