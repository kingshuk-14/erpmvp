package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;

/** Reverses an FI document that the same module posted through {@link PostingApi}. */
public record ReversalRequest(String companyCode, String documentNumber, LocalDate postingDate, String reason, String sourceModule,
                              String postedBy) {}
