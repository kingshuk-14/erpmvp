package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.LocalDate;

/**
 * One open item of the AP / AR sub-ledger, created from a journal line on a reconciliation account. Amounts are signed so that
 * an invoice is positive and a payment or credit memo negative (AR: debit minus credit; AP: credit minus debit).
 */
public record OpenItem(long id, String companyCode, String subledger, String partnerId, String entryNumber, int lineNo,
                       String accountCode, LocalDate itemDate, String currency, long amountTxn, long amountLocal,
                       long residualTxn, long residualLocal, String status, Long clearingId) {
    public boolean open() { return "OPEN".equals(status); }
}
