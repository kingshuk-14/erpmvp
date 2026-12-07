package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.pm.api.FailurePredictionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Stub prediction provider: closeness of the latest value to the alarm level and the share of rising steps in the series. A readable heuristic for demos and tests, NOT a trained model. */
@Component
public class HeuristicFailurePrediction implements FailurePredictionProvider {
    @Override public String id() { return "STUB"; }

    @Override
    public Prediction predict(Context c) {
        List<Point> s = c.series();
        if (s.size() < 3 || c.alarm() <= 0) return new Prediction(0, 30, "Fewer than three readings: no prediction.", "stub-1");
        double latest = s.get(s.size() - 1).value(), ratio = Math.max(0, Math.min(1.2, latest / c.alarm()));
        int rising = 0;
        for (int i = 1; i < s.size(); i++) if (s.get(i).value() > s.get(i - 1).value()) rising++;
        double share = (double) rising / (s.size() - 1);
        int bp = (int) Math.round(Math.min(1.0, Math.pow(ratio, 4) * 0.7 + share * 0.3) * 10000);
        return new Prediction(bp, 30, "Latest value " + round(latest) + " is " + Math.round(ratio * 100) + " % of the alarm level " + round(c.alarm()) + "; " + rising + " of " + (s.size() - 1) + " steps rose.", "stub-1");
    }

    private static String round(double v) { return String.valueOf(Math.round(v * 1000) / 1000.0); }
}
