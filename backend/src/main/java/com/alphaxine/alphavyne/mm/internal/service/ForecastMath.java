package com.alphaxine.alphavyne.mm.internal.service;

import java.util.ArrayList;
import java.util.List;

/** Statistical demand forecasting on a monthly series (doubles for the statistics; the result is rounded to thousandths and never feeds a posting). */
final class ForecastMath {
    private ForecastMath() {}

    static List<Long> movingAverage(List<Long> s, int n, int horizon) {
        int k = Math.max(1, Math.min(n, s.size()));
        double sum = 0;
        for (int i = s.size() - k; i < s.size(); i++) sum += s.get(i);
        return flat(sum / k, horizon);
    }

    static double level(List<Long> s, double alpha) {
        double l = s.get(0);
        for (int i = 1; i < s.size(); i++) l = alpha * s.get(i) + (1 - alpha) * l;
        return l;
    }

    static List<Long> exponential(List<Long> s, double alpha, int horizon) { return flat(level(s, alpha), horizon); }

    /** Seasonal baseline: mean level times the seasonal index of the month's position in the season; needs at least one full season. */
    static List<Long> seasonal(List<Long> s, int season, int horizon) {
        if (season < 2 || s.size() < season) throw new IllegalArgumentException("The seasonal baseline needs at least " + season + " months of history; there are " + s.size() + ".");
        double mean = s.stream().mapToLong(Long::longValue).average().orElse(0);
        double[] sum = new double[season]; int[] cnt = new int[season];
        for (int i = 0; i < s.size(); i++) { sum[i % season] += s.get(i); cnt[i % season]++; }
        List<Long> out = new ArrayList<>();
        for (int h = 0; h < horizon; h++) {
            int pos = (s.size() + h) % season;
            double idx = mean == 0 || cnt[pos] == 0 ? 1 : (sum[pos] / cnt[pos]) / mean;
            out.add(Math.max(0, Math.round(mean * idx)));
        }
        return out;
    }

    private static List<Long> flat(double v, int horizon) {
        List<Long> out = new ArrayList<>();
        for (int i = 0; i < horizon; i++) out.add(Math.max(0, Math.round(v)));
        return out;
    }

    /** One-step-ahead backtest over the history: mean absolute error (thousandths) and mean absolute percentage error in basis points (months with zero demand left out of the percentage). */
    static long[] backtest(List<Long> s, java.util.function.Function<List<Long>, Long> oneStep, int minTrain) {
        double abs = 0, pct = 0; int n = 0, np = 0;
        for (int t = Math.max(1, minTrain); t < s.size(); t++) {
            long f = oneStep.apply(s.subList(0, t)), a = s.get(t);
            abs += Math.abs(f - a); n++;
            if (a != 0) { pct += Math.abs((double) (f - a) / a); np++; }
        }
        return new long[] {n == 0 ? -1 : Math.round(abs / n), np == 0 ? -1 : Math.round(pct / np * 10_000), n};
    }
}
