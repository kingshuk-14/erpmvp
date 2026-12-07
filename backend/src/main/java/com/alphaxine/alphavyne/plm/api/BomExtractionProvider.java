package com.alphaxine.alphavyne.plm.api;

import java.util.List;

/**
 * Seam for AI assistance when turning a 3D model's structure into BOM candidates (PLM-009). The deterministic reader (STEP product structure, glTF node tree, OBJ groups) has already
 * produced {@link Candidate}s; a provider may clean names, merge duplicates, infer quantities and score confidence. The shipped provider {@code STUB} applies readable rules and is not a
 * model. A provider that sends data out of the network is {@link #external()} and is refused unless an administrator allows it (config {@code plm.ai.allow_external}, approval A-224).
 * Only the structure (names, identifiers, counts) is passed, as data, never the geometry.
 */
public interface BomExtractionProvider {
    String id();

    boolean external();

    List<Candidate> refine(String format, String fileName, List<Candidate> candidates);

    /** level 0 is the assembly itself; confidenceBp is the provider's confidence in basis points; note explains an adjustment or doubt. */
    record Candidate(String partNumber, String name, String parent, long qty, int level, String source, int confidenceBp, String note) {}
}
