package com.alphaxine.alphavyne.mm.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Expected supply of a material in a plant, for availability promising (SD-002). Purchasing reports open order quantities with their delivery dates, Production
 * reports open production orders and, for capable-to-promise, when it could finish a quantity given its capacity. Nothing here moves stock.
 */
public interface SupplyForecast {
    record Receipt(LocalDate date, long qtyMilli, String source) {}

    /** Open expected receipts (quantity not yet received), any order. */
    List<Receipt> receipts(String material, String plant);

    /** Earliest date the quantity could be produced from today on, with the current load on the work centres; empty if the material is not produced here or cannot be scheduled. */
    default Optional<LocalDate> capableToProduce(String material, String plant, long qtyMilli, LocalDate from) { return Optional.empty(); }
}
