package com.alphaxine.alphavyne.src.api;

import java.util.List;
import java.util.Optional;

/** The outcome of an awarded sourcing event as purchasing needs it to raise an order without re-keying (SRC-013). */
public interface AwardTerms {
    record Line(String material, String uom, long qtyMilli, long unitPrice) {}

    record Award(String event, String companyCode, String plant, String vendor, String currency, String bid, String contract, String paymentTerms, int leadTimeDays, List<Line> lines) {}

    /** The award of an event (RFQ/RFP) in status AWARDED, if any. */
    Optional<Award> award(String event);
}
