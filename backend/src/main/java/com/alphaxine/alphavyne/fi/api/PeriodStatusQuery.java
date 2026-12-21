package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;

/** Read-only: whether the ledger period of a date is closed, so that Controlling can follow the Finance period (CO-005). Never changes a period. */
public interface PeriodStatusQuery {
    /** @return true when the fiscal period that holds {@code date} exists and is CLOSED; false when it is open. An unknown period is reported as closed (fail closed). */
    boolean isClosed(String companyCode, LocalDate date);
}
