package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;

/**
 * Booking capital cost to an asset under construction from another module (FI-110, approval A-200): the settlement of a capex internal order, a project cost, a goods receipt for capital goods. FAILS CLOSED:
 * the call is refused unless fi.asset.auc.enabled and fi.asset.auc.capex_settlement_enabled are both on for the company code, the AuC is OPEN and the amount is in the company currency. The other module adapts later;
 * Finance never reads another module. The cost line is posted as event ASSET_AUC_CAPEX (asset under construction vs asset acquisition clearing); the caller owns the other side of its own posting.
 */
public interface AucApi {
    record CostRequest(String companyCode, String auc, LocalDate date, long amount, String description, String sourceModule, String sourceDocument, String itemType, String actor) {}

    record CostResult(String auc, int lineItem, String financeDocument) {}

    /** Idempotent per {@code sourceModule:sourceDocument}: a second call for a cost line already booked returns that line and posts nothing. */
    CostResult addCost(CostRequest request);

    /**
     * Reverses the cost line that {@code addCost} booked for {@code sourceModule:sourceDocument} (the ledger document is reversed, the line is marked reversed and leaves the AuC total). Refused when the line was already settled
     * to an asset (reverse that settlement first) or the AuC is not OPEN; a line that is already reversed is a no-op. Same switches as {@link #addCost} are NOT required (a reversal must work after a switch is turned off).
     */
    void reverseCost(String companyCode, String auc, String sourceModule, String sourceDocument, LocalDate date, String reason, String actor);
}
