package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/**
 * The TDS engine: a deduction is rate x base from a SIGNED {@code TDSCODE} record, threshold aware, and never from a constant in code. It computes; it does not post (callers post the
 * returned lines through {@link PostingApi}, in their own transaction, with one account-determination item per key) and it writes no ledger line itself.
 *
 * <p>Deviation from the specification text (docs/DECISIONS.md): the tree has no {@code PostingLine} or {@code Party} type, so the lines are the existing {@link PostingRequest.Item}
 * and a party is (company code, business partner, direction); a counter is kept per direction as well because a partner can be both customer and vendor.
 */
public interface TdsApi {
    /**
     * One payment line: the amounts are minor units of the document currency; {@code taxMinor} is the tax component shown separately on the invoice. {@code taxKnown} is false when the
     * split could not be found: a base rule that excludes tax is then REFUSED rather than guessed.
     */
    record Line(String ref, long grossMinor, long taxMinor, boolean taxKnown) {
        public Line(String ref, long grossMinor, long taxMinor) { this(ref, grossMinor, taxMinor, true); }
    }

    /**
     * @param code the TDSCODE to use, or null to use the one assigned to the party (TDSPARTY) on {@code date}; exactly one must be in force
     * @param direction {@link FiTds#RECEIVABLE} or {@link FiTds#PAYABLE}
     */
    record TdsRequest(String companyCode, String party, String direction, String code, LocalDate date, List<Line> lines) {}

    /** What one line contributes: its deduction base and its deduction. */
    record LineResult(String ref, long baseMinor, long deductedMinor) {}

    /**
     * @param applicable true only when a deduction greater than zero was computed
     * @param refused true when a deduction may be due but cannot be decided (no signed code, several codes in force, missing rate for no PAN...): fail closed, the caller raises an exception
     * @param reason why not applicable or refused (empty when applicable)
     * @param sectionRef the code's section reference text, opaque
     * @param warnings for example an expired certificate that fell back to the standard rate
     * @param noPanHigherRate true when the payee has no valid PAN on the vendor master and the higher rate of fi.tds.higher_rate_no_pan_bp was used (payable side, A-720): the payment goes ahead and Finance gets an exception to chase the PAN
     */
    record TdsComputation(boolean applicable, boolean refused, String reason, String code, String sectionRef, String taxYear, long baseMinor, int rateBp, long deductedMinor,
                          boolean thresholdCrossedOnThisPayment, String certificate, long certificateCoveredMinor, List<String> warnings, List<LineResult> lines, boolean noPanHigherRate) {
        public TdsComputation(boolean applicable, boolean refused, String reason, String code, String sectionRef, String taxYear, long baseMinor, int rateBp, long deductedMinor,
                              boolean thresholdCrossedOnThisPayment, String certificate, long certificateCoveredMinor, List<String> warnings, List<LineResult> lines) {
            this(applicable, refused, reason, code, sectionRef, taxYear, baseMinor, rateBp, deductedMinor, thresholdCrossedOnThisPayment, certificate, certificateCoveredMinor, warnings, lines, false);
        }
    }

    /** A counter row: payments so far in the tax year, what was deducted, the threshold of the code and what is left before it applies. */
    record TdsPosition(String companyCode, String party, String direction, String code, String taxYear, long ytdBaseMinor, long ytdDeductedMinor, long certificateBaseMinor,
                       long thresholdAggregateMinor, long remainingToThresholdMinor) {}

    record Party(String companyCode, String partyId, String direction) {}

    /** Read-only preview: does not lock or change the counter. The authoritative computation inside a posting transaction takes the row lock first (see TdsService). */
    TdsComputation compute(TdsRequest req);

    /** The posting items for the TDS receivable (Dr TDS receivable, Cr customer receivable) of a computation; event {@link FiTds#EVENT_RECEIVABLE_BOOK}, one item per line with a deduction. */
    List<PostingRequest.Item> receivableLines(TdsComputation c);

    /** The posting items for the TDS payable of a computation (WP-03); event {@code VENDOR_PAYMENT_TDS}. */
    List<PostingRequest.Item> payableLines(TdsComputation c);

    TdsPosition position(Party party, String code, String taxYear);
}
