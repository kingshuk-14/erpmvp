package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.Instant;

public record PostingRef(String companyCode, String sourceModule, String sourceType, String sourceId, String businessEvent,
                         String entryNumber, String postedBy, Instant postedAt, String trace) {}
