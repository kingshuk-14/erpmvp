package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.wm.api.ReplenishmentForecastProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Stub forecast provider (A-221): exponentially weighted moving average of daily demand (alpha 0.3, recent days weigh more, so a trend moves the estimate). Not a trained model; sends nothing out. */
@Component
public class StubForecast implements ReplenishmentForecastProvider {
    @Override public String id() { return "STUB"; }

    @Override
    public Forecast forecast(Series s) {
        List<Long> d = s.dailyMilli();
        if (d.isEmpty()) return new Forecast(0, 0, "stub-ewma-1", "No history.");
        double ewma = d.get(0), alpha = 0.3, ss = 0;
        for (int i = 1; i < d.size(); i++) { double err = d.get(i) - ewma; ss += err * err; ewma += alpha * err; }
        double std = d.size() > 1 ? Math.sqrt(ss / (d.size() - 1)) : 0;
        return new Forecast(Math.round(ewma), Math.round(std), "stub-ewma-1", "Exponentially weighted average of " + d.size() + " days (alpha 0.3), error spread as sigma. Stand-in for a forecasting model.");
    }
}
