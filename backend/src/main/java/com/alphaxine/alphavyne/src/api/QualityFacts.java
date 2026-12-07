package com.alphaxine.alphavyne.src.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** What sourcing needs from Quality Management for supplier scorecards: inspection lots of goods receipts and non-conformances raised against a supplier. Implemented by qm. */
public interface QualityFacts {
    /** @param reference the goods receipt the lot was created from; @param status IN_INSPECTION, ACCEPTED, ACCEPTED_DEVIATION or REJECTED. */
    record ReceiptLot(String lot, String material, String reference, long qtyMilli, String status, LocalDate date) {}

    record Ncr(String number, String supplier, String severity, String status, LocalDate date) {}

    List<ReceiptLot> receiptLots(LocalDate from, LocalDate to);

    List<Ncr> nonConformances(String supplier);

    /** The supplier quality score (basis points, 10000 = perfect) QM computes from decided lots and non-conformances in the period, when the supplier has any (QM-008). */
    default Optional<Long> supplierQualityBp(String supplier, LocalDate from, LocalDate to) { return Optional.empty(); }
}
