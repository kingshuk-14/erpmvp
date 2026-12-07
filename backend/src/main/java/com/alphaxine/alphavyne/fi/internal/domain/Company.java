package com.alphaxine.alphavyne.fi.internal.domain;

/**
 * Finance settings of a company code (the master record is in the org module). The ledger currency cannot change once
 * postings exist; the fiscal year starts in {@code fyStartMonth} (4 = April).
 */
public record Company(String code, String localCurrency, String groupCurrency, int fyStartMonth, String retainedEarningsAccount) {}
