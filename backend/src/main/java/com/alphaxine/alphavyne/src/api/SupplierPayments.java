package com.alphaxine.alphavyne.src.api;

import java.util.List;

/**
 * Payment status of a supplier's invoices (SRC-047). Finance owns the open items and payments; Sourcing may not import Finance or Materials, so Finance (or Materials, on its behalf) implements this interface and Sourcing reads it.
 * The default implementation in Sourcing reports {@code available() == false}: the portal then shows "not available" and never an invented status (fail closed).
 */
public interface SupplierPayments {
    /** One supplier invoice with its due date, what is still open and, when paid, the payment date and reference. Amounts are minor units. */
    record Payment(String company, String invoiceRef, String currency, long amount, long open, String dueDate, String paidOn, String paymentRef) {
        public String status() { return open <= 0 ? "PAID" : open < amount ? "PART_PAID" : "OPEN"; }
    }

    boolean available();

    List<Payment> forVendor(String vendor);
}
