package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.Instant;

public record Clearing(long id, String companyCode, String subledger, String partnerId, String kind, String note, Instant at, String by) {}
