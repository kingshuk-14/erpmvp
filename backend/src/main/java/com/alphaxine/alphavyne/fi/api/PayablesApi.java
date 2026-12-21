package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Read-only view of the vendor sub-ledger for other modules (MSME overdue tracking in Materials, payment status in the supplier portal). Materials and Sourcing may not import Finance internals, so this is
 * the only read path. Only vendor invoices are returned (credit memos, advances and payments on account are not); amounts are minor units of the document currency.
 */
public interface PayablesApi {
    /**
     * One vendor invoice. {@code open} is what is still unpaid; {@code paidOn} and {@code paymentRef} are set only when the invoice is fully cleared by a payment ({@code paidOn} is the date of the clearing payment item,
     * {@code paymentRef} the reference of the payment document, or its FI number when it has no reference).
     */
    record VendorInvoice(String company, String vendor, String entryNumber, String reference, LocalDate invoiceDate, LocalDate dueDate, String currency, long amount, long open, LocalDate paidOn, String paymentRef) {}

    /** @param company null = every company code that Finance runs; @param vendor null = all vendors; @param includeCleared false = only invoices with an open amount. */
    List<VendorInvoice> invoices(String company, String vendor, boolean includeCleared);
}
