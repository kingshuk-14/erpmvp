package com.alphaxine.alphavyne.fi.api;

import java.time.YearMonth;

/**
 * A check that another module contributes to the period-end close checklist (CO-022). The task of the checklist names the check; Finance asks the provider and shows its message. Read-only: a provider
 * posts nothing. A provider that cannot decide answers FAILED, never DONE.
 */
public interface CloseCheckProvider {
    record Result(boolean done, String message) {}

    /** The check name used in the CLOSE_TASK reference data and on the checklist task. */
    String check();

    Result evaluate(String companyCode, YearMonth period);
}
