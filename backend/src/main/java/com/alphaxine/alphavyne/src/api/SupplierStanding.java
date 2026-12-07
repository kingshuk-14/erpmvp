package com.alphaxine.alphavyne.src.api;

import java.util.List;
import java.util.Optional;

/**
 * The current scorecard (SRC-014) and risk snapshot (SRC-007) of suppliers, read-only, so Materials Management can gate orders and choose invitees without importing sourcing
 * internals (MM-003). Implemented by src. Scores are basis points or 0 to 100 exactly as sourcing computes them; nothing is recomputed on the way.
 */
public interface SupplierStanding {
    /** @param scorecardTier A, B or C (null when the supplier has no current scorecard); @param riskTier LOW, MEDIUM or HIGH (null when there is no risk snapshot). */
    record Standing(String vendor, String scorecardTier, Long scorecardOverall, Long otifBp, Long qualityBp, Long responseBp, List<String> flags, String scorecardTo, String riskTier, Long riskScore, List<String> riskNotes, String riskAsOf) {}

    Optional<Standing> of(String vendor);

    /** Every supplier that has a current scorecard or risk snapshot, by vendor number. */
    List<Standing> all();
}
