package com.alphaxine.alphavyne.qm.api;

import java.util.List;

/**
 * Provider seam for the natural-language grouping of warranty and field-defect descriptions (QM-010). The shipped provider ({@code STUB}) is a deterministic lexical grouping,
 * not a language model; a cloud or on-prem model is added as another implementation behind this interface (see approval A-10 for data egress) and selected by config
 * {@code qm.nlp.provider}. Text is passed as data only.
 */
public interface DefectNlpProvider {
    String id();

    /** Groups the texts; every index appears in exactly one cluster. {@code minSimilarity} is between 0 and 1. */
    List<Cluster> cluster(List<String> texts, double minSimilarity);

    record Cluster(List<Integer> members, List<String> terms) {}
}
