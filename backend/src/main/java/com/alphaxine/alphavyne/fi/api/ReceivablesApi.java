package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/** Read-only view of the customer sub-ledger for other modules (SD credit check and billing status, CRM customer view). */
public interface ReceivablesApi {
    /** @param amount signed original amount in the transaction currency (invoice positive, payment or credit memo negative); @param residual what is still open. */
    record Receivable(long itemId, String entryNumber, LocalDate itemDate, String currency, long amount, long residual) {}

    /** Open customer items in the transaction currency. */
    List<Receivable> open(String company, String customer);

    /** Open balance of a customer in the company's local currency (invoices minus unapplied payments and credit memos). */
    long openBalanceLocal(String company, String customer);

    /** Open amount of the receivable that FI document {@code entryNumber} created; 0 if it is cleared or has no customer item. */
    long residualOf(String company, String entryNumber);
}
