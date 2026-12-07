package com.alphaxine.alphavyne.pm.api;

import java.time.Instant;
import java.util.List;

/**
 * Provider seam for ML failure prediction on sensor series (PM-003). The shipped provider ({@code STUB}) is a transparent heuristic over the latest value and the share of rising steps,
 * not a trained model; an on-prem or cloud model service is another implementation (config {@code pm.predictive.provider}; approval A-31 covers data egress and model validation).
 * Only the series of one equipment and measure is passed, as data.
 */
public interface FailurePredictionProvider {
    String id();

    Prediction predict(Context context);

    record Point(Instant at, double value) {}

    record Context(String equipment, String measure, String unit, double warn, double alarm, List<Point> series) {}

    /** probabilityBp: chance of crossing the alarm level within horizonDays, in basis points. */
    record Prediction(int probabilityBp, int horizonDays, String rationale, String modelVersion) {}
}
