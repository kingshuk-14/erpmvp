package com.alphaxine.alphavyne.wm.api;

/**
 * What inventory management needs from the warehouse: whether a storage location is bin-managed and the stock movements into and out of its bins.
 * All methods join the caller's transaction; quantities are whole thousandths of the base unit.
 */
public interface WarehouseApi {
    /** True if the storage location has storage bins (it is then managed by WM). */
    boolean isManaged(String plant, String sloc);

    /** Goods receipt: books the quantity into the receiving bin and opens a putaway task (with a suggested bin when the strategy finds one). */
    void receive(String plant, String sloc, String material, long qtyMilli, String reference, String actor);

    /** Takes a goods receipt back out of the receiving bin; refused if the quantity has already been put away. */
    void reverseReceipt(String plant, String sloc, String material, long qtyMilli, String reference, String actor);

    /** Goods issue: consumes quantity that was staged in the issue bin by confirmed pick tasks; refused if not enough is staged. */
    void issue(String plant, String sloc, String material, long qtyMilli, String reference, String actor);

    /** Plans and creates the pick tasks (storage bins to the issue bin) for a quantity; returns the task numbers. Refused if the bins cannot supply the quantity. */
    java.util.List<String> pickTasks(String plant, String sloc, String material, long qtyMilli, String reference, String actor);
}
