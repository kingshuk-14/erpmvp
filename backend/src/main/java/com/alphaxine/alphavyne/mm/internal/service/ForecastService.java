package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.DemandForecastProvider;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Demand forecasting (MM-008): the monthly issues of a material (goods issues from the material documents) are forecast by moving average, exponential smoothing or a seasonal
 * baseline, with a one-step-ahead backtest (error in thousandths and in basis points). Method ML hands the same series to a {@link DemandForecastProvider}; the built-in STUB is a
 * straight-line trend and says so. A forecast is advice for planners: nothing is posted or ordered from it.
 */
@Service("mmForecastService")   // explicit: crm.internal.service.ForecastService has the same simple name (default bean names would collide at start-up)
public class ForecastService {
    private final StockService stock;
    private final ConfigApi config;
    private final Clock clock;
    private final List<DemandForecastProvider> providers;

    public ForecastService(StockService stock, ConfigApi config, Clock clock, List<DemandForecastProvider> providers) { this.stock = stock; this.config = config; this.clock = clock; this.providers = providers; }

    /** Monthly issue quantities (thousandths), oldest first, ending with the current month; months without issues are zero. */
    public Map<String, Long> history(String material, String plant) {
        int months = (int) config.number(MmMaterialsConfigKeys.FC_MONTHS, null);
        YearMonth now = YearMonth.now(clock), from = now.minusMonths(months - 1L);
        TreeMap<String, Long> out = new TreeMap<>();
        for (YearMonth m = from; !m.isAfter(now); m = m.plusMonths(1)) out.put(m.toString(), 0L);
        for (Doc d : stock.history(material, plant, 1_000_000)) {
            String type = Data.str(d.data(), "movementType");
            long q = Data.lng(d.data(), "qtyMilli");
            if (type == null || !type.startsWith("GI_") || q >= 0 || d.docDate() == null) continue;
            String key = YearMonth.from(d.docDate()).toString();
            if (out.containsKey(key)) out.merge(key, -q, Long::sum);
        }
        return out;
    }

    public Map<String, Object> forecast(String material, String plant, String method, int horizon) {
        Map<String, Long> h = history(material, plant);
        return forecastSeries(material, plant, new ArrayList<>(h.values()), new ArrayList<>(h.keySet()), method, horizon);
    }

    public Map<String, Object> forecastSeries(String material, String plant, List<Long> series, List<String> months, String methodIn, int horizon) {
        if (horizon < 1 || horizon > 36) throw new PlatformException.Invalid("The horizon is 1 to 36 months.");
        String method = (methodIn == null || methodIn.isBlank() ? config.string(MmMaterialsConfigKeys.FC_METHOD, null) : methodIn).trim().toUpperCase(Locale.ROOT);
        int n = (int) config.number(MmMaterialsConfigKeys.FC_N, null), season = (int) config.number(MmMaterialsConfigKeys.FC_SEASON, null);
        double alpha = config.number(MmMaterialsConfigKeys.FC_ALPHA, null) / 10_000.0;
        if (series.isEmpty() || series.stream().allMatch(x -> x == 0)) throw new PlatformException.Invalid("There is no issue history to forecast from.");
        List<Long> f; String note = null, model = null;
        long[] bt;
        try {
            switch (method) {
                case "MOVING_AVERAGE" -> { f = ForecastMath.movingAverage(series, n, horizon); bt = ForecastMath.backtest(series, s -> ForecastMath.movingAverage(s, n, 1).get(0), 1); }
                case "EXPONENTIAL" -> { f = ForecastMath.exponential(series, alpha, horizon); bt = ForecastMath.backtest(series, s -> ForecastMath.exponential(s, alpha, 1).get(0), 1); }
                case "SEASONAL" -> { f = ForecastMath.seasonal(series, season, horizon); bt = ForecastMath.backtest(series, s -> s.size() < season ? ForecastMath.movingAverage(s, n, 1).get(0) : ForecastMath.seasonal(s, season, 1).get(0), season); }
                case "ML" -> {
                    String id = config.string(MmMaterialsConfigKeys.FC_PROVIDER, null);
                    DemandForecastProvider p = providers.stream().filter(x -> x.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No forecast provider '" + id + "' is installed (config " + MmMaterialsConfigKeys.FC_PROVIDER + ")."));
                    DemandForecastProvider.Result r;
                    try { r = p.forecast(new DemandForecastProvider.Request(material, plant, series, horizon)); } catch (RuntimeException e) { throw new PlatformException.Invalid("The forecast provider " + p.id() + " failed: " + e.getMessage()); }
                    f = r.forecast(); note = r.note(); model = p.id() + " " + r.modelVersion();
                    bt = ForecastMath.backtest(series, s -> p.forecast(new DemandForecastProvider.Request(material, plant, s, 1)).forecast().get(0), 3);
                }
                default -> throw new PlatformException.Invalid("Method must be MOVING_AVERAGE, EXPONENTIAL, SEASONAL or ML.");
            }
        } catch (IllegalArgumentException e) { throw new PlatformException.Invalid(e.getMessage()); }
        List<Map<String, Object>> fc = new ArrayList<>();
        YearMonth start = months.isEmpty() ? YearMonth.now(clock) : YearMonth.parse(months.get(months.size() - 1)).plusMonths(1);
        for (int i = 0; i < f.size(); i++) fc.add(Data.mapOf("month", start.plusMonths(i).toString(), "qtyMilli", f.get(i)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("material", material); out.put("plant", plant); out.put("method", method); out.put("model", model); out.put("note", note);
        out.put("history", months.isEmpty() ? series : new ArrayList<Object>(java.util.stream.IntStream.range(0, series.size()).mapToObj(i -> Data.mapOf("month", months.get(i), "qtyMilli", series.get(i))).toList()));
        out.put("forecast", fc); out.put("backtestMaeMilli", bt[0]); out.put("backtestMapeBp", bt[1]); out.put("backtestPoints", bt[2]);
        return out;
    }
}
