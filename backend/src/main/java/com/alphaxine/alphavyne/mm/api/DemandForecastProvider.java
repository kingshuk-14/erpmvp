package com.alphaxine.alphavyne.mm.api;

import java.util.List;

/** Adapter for a machine-learning demand model (MM-008). The built-in STUB is a straight-line trend, not a trained model; a real provider (cloud or on-prem) needs approval A-10 for the data it may see. */
public interface DemandForecastProvider {
    /** @param monthly history, oldest first, quantity per month in thousandths. */
    record Request(String material, String plant, List<Long> monthly, int horizon) {}

    record Result(List<Long> forecast, String modelVersion, String note) {}

    String id();

    Result forecast(Request request);
}
