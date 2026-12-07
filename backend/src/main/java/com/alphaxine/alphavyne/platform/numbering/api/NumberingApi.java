package com.alphaxine.alphavyne.platform.numbering.api;

/**
 * Issues document / master data numbers from configured ranges. Runs in the caller's transaction: if the caller
 * rolls back, the number is returned to the range (gapless). Throws if no active range is configured.
 */
public interface NumberingApi {
    /** @param scope company code or "*"; @param fiscalYear start year of the fiscal year, or 0 if not year-dependent. */
    String next(String objectKey, String scope, int fiscalYear);

    /**
     * Creates the range if none exists for (objectKey, scope, fiscalYear); never changes an existing range (so Admin Console edits survive restarts).
     * Modules call this at start-up for the document types they own.
     */
    void ensureRange(String objectKey, String scope, int fiscalYear, String prefix, int padLength, String description);
}
