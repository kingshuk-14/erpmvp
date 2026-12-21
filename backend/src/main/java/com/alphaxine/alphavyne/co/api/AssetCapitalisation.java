package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.fi.api.LineDimensions;
import java.time.LocalDate;

/**
 * Port through which Controlling and Project System capitalise settled cost to an asset under construction or a fixed asset (CO-027, PS-034, CO-046). Fixed Assets (gap wave W3 FI, worktree w60) provides the
 * implementation, as an adapter in the application wiring because Finance cannot import Controlling. Until a real implementation is registered every caller FAILS CLOSED: a settlement with an asset receiver is
 * refused and nothing is posted. The placeholder bean that ships in each module answers {@code available() == false}.
 *
 * <p>Implementations post through the ledger in the caller's transaction (the same rule as the posting API) and must be idempotent per {@code sourceModule:sourceType:sourceId}.
 */
public interface AssetCapitalisation {
    /** @param asset the asset or asset-under-construction number named by the settlement rule; @param ledger dimensions of the lines (project, WBS, cost centre); may be null */
    record Request(String companyCode, String asset, long amount, String currency, LocalDate date, String sourceModule, String sourceType, String sourceId, String text, LineDimensions ledger, String by) {}

    record Result(String documentNumber, String assetNumber) {}

    /** False for the fail-closed placeholder; true for a real implementation. */
    boolean available();

    /** Whether the implementation can capitalise for this company code now (its own switches are on). The placeholder and plain implementations answer {@link #available()}; callers that know the company use this one so that a refusal comes before any cost moves. */
    default boolean availableFor(String companyCode) { return available(); }

    /** Capitalises {@code amount} (positive, minor units of {@code currency}) to the asset; returns the ledger document. */
    Result capitalise(Request request);

    /** Reverses what {@link #capitalise} did for the source. */
    void reverse(String companyCode, String sourceModule, String sourceType, String sourceId, LocalDate date, String reason, String by);

    /** The placeholder: capitalisation is refused until Fixed Assets provides the asset-under-construction settlement. */
    class FailClosed implements AssetCapitalisation {
        private static com.alphaxine.alphavyne.platform.common.PlatformException refuse() {
            return new com.alphaxine.alphavyne.platform.common.PlatformException.Conflict("Capitalisation to an asset under construction needs the Fixed Assets settlement (gap wave W3, not available yet); nothing was posted.");
        }

        @Override public boolean available() { return false; }
        @Override public Result capitalise(Request request) { throw refuse(); }
        @Override public void reverse(String companyCode, String sourceModule, String sourceType, String sourceId, LocalDate date, String reason, String by) { throw refuse(); }
    }
}
