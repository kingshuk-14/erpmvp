package com.alphaxine.alphavyne.wm.api;

import java.util.List;

/**
 * Seam for demand forecasting behind replenishment suggestions (WM-005). The built-in statistical baseline (mean and standard deviation of daily demand over a look-back window)
 * needs no provider; a provider (config {@code wm.replen.provider}) may replace the demand estimate. The shipped provider {@code STUB} is a trend-weighted moving average, not a trained
 * model; an on-prem or cloud AI forecaster goes through the platform AI gateway and its data-class controls (approval A-221). Only the daily quantity series of one material is passed, as data.
 */
public interface ReplenishmentForecastProvider {
    String id();

    Forecast forecast(Series series);

    /** dailyMilli: demand per day, oldest first, in thousandths of the base unit. */
    record Series(String material, String plant, String storageLocation, List<Long> dailyMilli) {}

    record Forecast(long meanMilliPerDay, long stdMilliPerDay, String model, String rationale) {}
}
