package com.alphaxine.alphavyne.src.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What sourcing needs to know about purchasing history (spend analytics, supplier scorecards, risk, maverick-spend detection). Declared here and implemented by
 * Materials Management, so sourcing never imports mm (the dependency stays mm to src). Read-only; quantities are whole thousandths, money in minor units.
 */
public interface ProcurementFacts {
    /**
     * One purchase-order line of an order that was released (not draft, not cancelled).
     * {@code firstFullReceipt}: posting date of the receipt that brought the received quantity up to the ordered one, null if not fully received (or reversed).
     */
    record OrderLine(String po, long line, String company, String plant, String vendor, String material, String uom, long qtyMilli, long unitPrice, long value, String currency,
                     LocalDate orderDate, LocalDate deliveryDate, String contract, String poStatus, long receivedMilli, long invoicedMilli, LocalDate firstFullReceipt, String createdBy) {}

    /** Order lines whose order date lies in [from, to] (either bound may be null). */
    List<OrderLine> orderLines(LocalDate from, LocalDate to);

    /** The vendor of the purchase order a goods receipt was posted against. */
    Optional<String> vendorOfReceipt(String goodsReceipt);
}
