package com.alphaxine.alphavyne.qm.api;

/**
 * What Quality Management needs from Materials Management at a usage decision: stock that a goods receipt put into quality inspection is released
 * to unrestricted stock or blocked. Defined here and implemented in mm, so the module graph stays acyclic. Joins the caller's transaction.
 */
public interface QualityStockLink {
    enum Decision { RELEASE, BLOCK }

    /** Moves the stock held in quality inspection for the lot (no-op when the lot's goods receipt did not put its stock there). */
    void decided(String reference, String lot, String material, String plant, Decision decision, String actor);

    /** True when the stock of the lot is still in quality inspection. */
    boolean holdsStock(String reference, String lot, String material);
}
