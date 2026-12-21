package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.Map;

/** Fiscal year and period of a date under the variant chosen in configuration ({@code fi.fiscal.variant}, PLATFORM-032). Fails closed: no variant chosen, or a variant that does not exist, is a refusal, never a guess. Reference data only: it does not open or close any posting period. */
public interface FiscalPeriods {
    Map<String, Object> of(LocalDate date);
}
