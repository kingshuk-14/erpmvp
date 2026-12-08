package com.alphaxine.alphavyne.fi.api;

import java.util.Optional;

/**
 * Lets Finance find out how an invoice splits into net and separately shown tax (to exclude the tax from a TDS base) without reading another module's data. The module that holds the
 * invoice (Sales for customer invoices, Materials for vendor invoices) publishes an implementation. When nothing is found Finance does NOT guess: with a base rule that excludes tax the
 * deduction is refused and an exception is raised (fail closed).
 */
public interface InvoiceTaxSplit {
    /** Amounts are minor units of the document currency; {@code sourceKind} and {@code sourceNumber} identify the business document. */
    record Split(String sourceKind, String sourceNumber, long netMinor, long taxMinor) {}

    /** @param direction {@link FiTds#RECEIVABLE} (customer invoice) or {@link FiTds#PAYABLE} (vendor invoice); @param fiNumber the accounting document of the invoice */
    Optional<Split> find(String companyCode, String direction, String fiNumber);
}
