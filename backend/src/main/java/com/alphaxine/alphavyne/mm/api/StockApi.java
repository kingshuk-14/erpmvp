package com.alphaxine.alphavyne.mm.api;

/**
 * What other modules (SD deliveries, PP production orders, QM) need from inventory management. Every method joins the caller's transaction and moves
 * stock and valuation only; the caller posts the accounting through the PostingApi with the values returned here. Quantities are whole thousandths.
 */
public interface StockApi {
    /** @param valuationClass account-determination class of the material; @param value signed inventory value moved, in minor units of the company currency. */
    record Moved(String valuationClass, String priceControl, long value) {}

    /** Quantity of the material in the plant, all storage locations. */
    long available(String material, String plant);

    /** Quantity in one storage location. */
    long availableIn(String material, String plant, String sloc);

    /** Quantity in the plant that is not earmarked by an open reservation (stock minus reservations). */
    long availableToPromise(String material, String plant);

    /** Current price per base unit (moving average or standard) in minor units; 0 if the material has no valuation setup or no stock. */
    long unitPrice(String material, String plant);

    /** Goods issue at the current price (WM-managed locations consume what picking staged). */
    Moved issue(String material, String plant, String sloc, long qtyMilli, String source, String actor);

    /**
     * Goods issue that takes the stock earmarked by the named open reservation (the cost object's own reservation, see {@link ReservationApi}); stock earmarked for other
     * cost objects stays protected. A null reservation behaves like the issue without one. The caller records the consumption with {@link ReservationApi#consume}.
     */
    default Moved issue(String material, String plant, String sloc, long qtyMilli, String source, String actor, String reservation) { return issue(material, plant, sloc, qtyMilli, source, actor); }

    /** Receipt at a given value (customer return, production receipt). Standard-price materials are valued at the standard price instead; the value actually booked is returned. */
    Moved receive(String material, String plant, String sloc, long qtyMilli, long value, String movementType, String source, String actor);
}
