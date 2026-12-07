package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.Instant;

public record FiscalYearClose(String companyCode, int fy, Instant closedAt, String closedBy, String retainedEarningsAccount, String closingEntries) {}
