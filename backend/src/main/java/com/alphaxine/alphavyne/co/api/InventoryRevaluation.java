package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;

/**
 * Port through which Controlling asks Materials and Finance to revalue existing stock when a standard cost estimate changes the standard price (CO-073): the stock value changes, the price-difference or revaluation
 * account takes the difference. Materials owns the stock valuation and Finance the ledger, so the implementation is an adapter in the application wiring (not part of this branch). Until one registers, every caller FAILS CLOSED:
 * a price-change document is refused and nothing is posted or changed. The placeholder that ships answers {@code available() == false}.
 */
public interface InventoryRevaluation {
    /** @param newUnitPrice standard price per base unit in minor units; @param qtyMilli stock in milli-units at the time; @param amount (new minus old) times quantity in minor units, signed */
    record Request(String companyCode, String material, String plant, long newUnitPrice, long qtyMilli, long amount, LocalDate date, String sourceModule, String sourceType, String sourceId, String text, String by) {}

    record Result(String documentNumber) {}

    boolean available();

    Result revalue(Request request);

    void reverse(String companyCode, String sourceModule, String sourceType, String sourceId, LocalDate date, String reason, String by);

    class FailClosed implements InventoryRevaluation {
        private static com.alphaxine.alphavyne.platform.common.PlatformException refuse() {
            return new com.alphaxine.alphavyne.platform.common.PlatformException.Conflict("Revaluation of existing stock needs the Materials and Finance price-change posting (not available yet); nothing was posted or changed.");
        }
        @Override public boolean available() { return false; }
        @Override public Result revalue(Request request) { throw refuse(); }
        @Override public void reverse(String companyCode, String sourceModule, String sourceType, String sourceId, LocalDate date, String reason, String by) { throw refuse(); }
    }
}
