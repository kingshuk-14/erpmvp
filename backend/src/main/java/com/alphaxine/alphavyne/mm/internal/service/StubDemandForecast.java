package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.DemandForecastProvider;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Stand-in for an ML demand model: a least-squares straight line through the history. It is NOT a trained model and contacts nobody. */
@Component
public class StubDemandForecast implements DemandForecastProvider {
    @Override public String id() { return "STUB"; }

    @Override
    public Result forecast(Request r) {
        List<Long> s = r.monthly();
        int n = s.size();
        double sx = 0, sy = 0, sxy = 0, sxx = 0;
        for (int i = 0; i < n; i++) { sx += i; sy += s.get(i); sxy += (double) i * s.get(i); sxx += (double) i * i; }
        double den = n * sxx - sx * sx, slope = n < 2 || den == 0 ? 0 : (n * sxy - sx * sy) / den, icpt = (sy - slope * sx) / n;
        List<Long> out = new ArrayList<>();
        for (int h = 0; h < r.horizon(); h++) out.add(Math.max(0, Math.round(icpt + slope * (n + h))));
        return new Result(out, "linear-trend-1", "Stub provider: a straight-line trend, not a trained model.");
    }
}
