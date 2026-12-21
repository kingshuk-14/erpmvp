package com.alphaxine.alphavyne.src.api;

/**
 * What Sourcing needs from Purchasing to apply a supplier's accepted delivery-date proposal to the purchase order (SRC-044). Sourcing may not import Materials, so Materials implements this interface (mm.internal).
 */
public interface OrderChangeApplier {
    /** Sets the delivery date on the lines of the order that are not yet received. Returns the number of lines changed; refuses an order that is closed or cancelled. */
    int applyPromisedDate(String po, String promisedDate, String actor);
}
