package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.Instant;

/** Maps (event, account key, dimensions) to a GL account. "*" matches anything. */
public record DeterminationRule(long id, String eventCode, String accountKey, String companyCode, String materialGroup, String plant,
                                String partnerGroup, String taxCode, String accountCode, String description, boolean active,
                                Instant createdAt, String createdBy) {
    public static final String ANY = "*";

    /** Dimension names accepted in a posting request. */
    public static final java.util.List<String> DIMENSIONS = java.util.List.of("materialGroup", "plant", "partnerGroup", "taxCode");

    /** Higher = more specific. Distinct powers of two, so two different rules can never tie (see V2 migration comment). */
    public int specificity() {
        return (companyCode.equals(ANY) ? 0 : 16) + (taxCode.equals(ANY) ? 0 : 8) + (partnerGroup.equals(ANY) ? 0 : 4)
                + (materialGroup.equals(ANY) ? 0 : 2) + (plant.equals(ANY) ? 0 : 1);
    }

    public boolean matches(String company, java.util.Map<String, String> dims) {
        return (companyCode.equals(ANY) || companyCode.equals(company))
                && (materialGroup.equals(ANY) || materialGroup.equals(dims.get("materialGroup")))
                && (plant.equals(ANY) || plant.equals(dims.get("plant")))
                && (partnerGroup.equals(ANY) || partnerGroup.equals(dims.get("partnerGroup")))
                && (taxCode.equals(ANY) || taxCode.equals(dims.get("taxCode")));
    }
}
