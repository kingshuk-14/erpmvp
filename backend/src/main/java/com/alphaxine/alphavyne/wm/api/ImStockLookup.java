package com.alphaxine.alphavyne.wm.api;

import java.util.List;

/** What the warehouse asks Inventory Management for the reconciliation of bin stock with book stock, so that the warehouse does not depend on it. Implemented by Materials Management. */
public interface ImStockLookup {
    /** Book stock of one material in one storage location, in thousandths of the base unit. */
    record Row(String material, long qtyMilli) {}

    /** Every material with book stock in the storage location. */
    List<Row> stockAt(String plant, String storageLocation);
}
