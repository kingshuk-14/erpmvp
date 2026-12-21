package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Statistical process control (QM-005): X-bar and R charts per measured process parameter from subgroups of readings, control limits from the baseline subgroups with
 * the published Shewhart constants (A2, D3, D4, d2 for subgroup sizes 2 to 10), capability (Cp, Cpk from the within-subgroup sigma Rbar/d2; Pp, Ppk from the overall
 * standard deviation) and rule-based signals (Nelson rules 1 to 6 on the X-bar chart, rule 1 on the R chart, readings outside the specification). Statistics are computed
 * in floating point from quantities held in thousandths; they are indicators for people, never inputs to a posting. Which rules run is configuration (qm.spc.rules).
 */
@Service
@SuppressWarnings("unchecked")
public class SpcService {
    // subgroup size n -> {A2, D3, D4, d2}
    private static final double[][] K = {null, null,
            {1.880, 0, 3.267, 1.128}, {1.023, 0, 2.574, 1.693}, {0.729, 0, 2.282, 2.059}, {0.577, 0, 2.114, 2.326}, {0.483, 0, 2.004, 2.534},
            {0.419, 0.076, 1.924, 2.704}, {0.373, 0.136, 1.864, 2.847}, {0.337, 0.184, 1.816, 2.970}, {0.308, 0.223, 1.777, 3.078}};
    static final String[] RULE_TEXT = {null, "Point beyond the 3-sigma control limit", "9 points in a row on one side of the centre line", "6 points in a row steadily rising or falling",
            "14 points in a row alternating up and down", "2 of 3 points beyond 2 sigma on the same side", "4 of 5 points beyond 1 sigma on the same side"};

    private final RecordStores stores;
    private final ConfigApi config;

    public SpcService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("qm"); }

    public Doc paramBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        long n = Data.lng(d.data(), "subgroupSize");
        if (n < 2 || n > 10) errors.add("The subgroup size must be between 2 and 10 readings (a chart of individual readings is not built).");
        if (d.data().get("lsl") != null && d.data().get("usl") != null && Qty.milli(d.data(), "lsl") >= Qty.milli(d.data(), "usl")) errors.add("The lower specification limit must be below the upper limit.");
        if (d.data().get("baseline") != null && Data.lng(d.data(), "baseline") < 0) errors.add("The baseline cannot be negative.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc sampleBeforeSave(Doc d) {
        Doc p = store().find(QmDocTypes.SPCPARAM, Data.str(d.data(), "parameter")).orElseThrow(() -> new PlatformException.Invalid("Process parameter not found."));
        if (!"ACTIVE".equals(p.status())) throw new PlatformException.Invalid("Parameter " + p.number() + " is " + p.status() + "; readings can only be recorded for an active parameter.");
        long n = Data.lng(p.data(), "subgroupSize"), got = Data.lines(d.data()).size();
        if (got != n) throw new PlatformException.Invalid("Parameter " + p.number() + " takes subgroups of " + n + " readings; this one has " + got + ".");
        return d;
    }

    /** The rules that run and their run lengths: a rule set of reference data (named by the parameter, else by qm.spc.ruleset), else the plain list in qm.spc.rules with the default lengths. */
    record RuleSet(String code, Set<Integer> rules, int run, int trend, int alternating) {}

    private static Set<Integer> parseRules(String s) {
        Set<Integer> out = new TreeSet<>();
        for (String t : (s == null || s.isBlank() ? "1,2,3,4,5,6" : s).split("[,;\\s]+")) { try { int r = Integer.parseInt(t.trim()); if (r >= 1 && r <= 6) out.add(r); } catch (NumberFormatException ignored) { /* skip */ } }
        return out;
    }

    RuleSet ruleSet(Doc param) {
        String named = param == null ? null : Data.str(param.data(), "ruleset");
        final String code = named != null && !named.isBlank() ? named : config.string(QmConfig.Keys.SPC_RULESET, null);
        if (code == null || code.isBlank()) return new RuleSet(null, parseRules(config.string(QmConfig.Keys.SPC_RULES, null)), 9, 6, 14);
        Doc rs = store().find("ref." + QmDocTypes.SPC_RULESET, code).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.Invalid("SPC rule set " + code + " is not configured or is switched off; no signal rules can run (fail closed). Maintain it under Configuration."));
        Set<Integer> rules = parseRules(Data.str(rs.data(), "rules"));
        if (rules.isEmpty()) throw new PlatformException.Invalid("SPC rule set " + code + " names no rule (1 to 6).");
        return new RuleSet(code, rules, len(rs, "runLength", 9), len(rs, "trendLength", 6), len(rs, "alternatingLength", 14));
    }

    private static int len(Doc rs, String key, int dflt) {
        if (rs.data().get(key) == null) return dflt;
        long v = Data.lng(rs.data(), key);
        if (v < 2 || v > 50) throw new PlatformException.Invalid("SPC rule set " + rs.number() + ": " + key + " must be between 2 and 50.");
        return (int) v;
    }

    private static double[] vals(Doc s) { return Data.lines(s.data()).stream().mapToDouble(l -> Qty.milli(l.get("value")) / 1000.0).toArray(); }

    private static double r4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private static Double r4(Double v) { return v == null || v.isNaN() || v.isInfinite() ? null : r4(v.doubleValue()); }

    /** Charts, limits, capability and signals of one parameter. */
    public Map<String, Object> chart(String parameter) {
        Doc p = store().find(QmDocTypes.SPCPARAM, parameter).orElseThrow(() -> new PlatformException.NotFound("Parameter " + parameter + " not found."));
        int n = (int) Data.lng(p.data(), "subgroupSize");
        List<Doc> samples = new ArrayList<>(store().list(RecordStore.Query.of(QmDocTypes.SPCSAMPLE).data("parameter", p.number()).limit(100000)));
        samples.sort(Comparator.comparing(Doc::createdAt).thenComparing(Doc::number));
        int k = samples.size();
        double[] xbar = new double[k], rng = new double[k];
        List<Double> all = new ArrayList<>();
        for (int i = 0; i < k; i++) {
            double[] v = vals(samples.get(i));
            double sum = 0, lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (double x : v) { sum += x; lo = Math.min(lo, x); hi = Math.max(hi, x); all.add(x); }
            xbar[i] = sum / v.length; rng[i] = hi - lo;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("parameter", p.number()); out.put("name", Data.str(p.data(), "name")); out.put("unit", Data.str(p.data(), "unit")); out.put("subgroupSize", n); out.put("subgroups", k);
        Double lsl = p.data().get("lsl") == null ? null : Qty.milli(p.data(), "lsl") / 1000.0, usl = p.data().get("usl") == null ? null : Qty.milli(p.data(), "usl") / 1000.0;
        out.put("lsl", lsl); out.put("usl", usl); out.put("target", p.data().get("target") == null ? null : Qty.milli(p.data(), "target") / 1000.0);
        long baseCfg = p.data().get("baseline") != null && Data.lng(p.data(), "baseline") > 0 ? Data.lng(p.data(), "baseline") : config.number(QmConfig.Keys.SPC_BASELINE, null);
        int base = baseCfg <= 0 ? k : (int) Math.min(baseCfg, k);
        out.put("baselineSubgroups", base);
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < k; i++) points.add(new LinkedHashMap<>(Data.mapOf("no", i + 1, "sample", samples.get(i).number(), "xbar", r4(xbar[i]), "range", r4(rng[i]), "signals", new ArrayList<String>())));
        out.put("points", points);
        if (base < 2) { out.put("status", "NOT_ENOUGH_DATA"); out.put("message", "At least 2 subgroups are needed to compute control limits."); out.put("signals", List.of()); return out; }

        double xbb = 0, rbar = 0;
        for (int i = 0; i < base; i++) { xbb += xbar[i]; rbar += rng[i]; }
        xbb /= base; rbar /= base;
        double[] c = K[n];
        double sigmaX = c[0] * rbar / 3.0;                                   // sigma of the subgroup mean = A2 * Rbar / 3
        double ucl = xbb + c[0] * rbar, lcl = xbb - c[0] * rbar, uclR = c[2] * rbar, lclR = c[1] * rbar;
        out.put("xbarChart", Data.mapOf("center", r4(xbb), "ucl", r4(ucl), "lcl", r4(lcl)));
        out.put("rChart", Data.mapOf("center", r4(rbar), "ucl", r4(uclR), "lcl", r4(lclR)));

        double sigmaW = rbar / c[3], mean = all.stream().mapToDouble(Double::doubleValue).average().orElse(xbb);
        double ss = 0;
        for (double x : all) ss += (x - mean) * (x - mean);
        double sigmaO = all.size() > 1 ? Math.sqrt(ss / (all.size() - 1)) : 0;
        Map<String, Object> cap = new LinkedHashMap<>();
        cap.put("mean", r4(mean)); cap.put("sigmaWithin", r4(sigmaW)); cap.put("sigmaOverall", r4(sigmaO));
        if (lsl != null && usl != null && sigmaW > 0) cap.put("cp", r4((usl - lsl) / (6 * sigmaW)));
        if (sigmaW > 0 && (lsl != null || usl != null)) {
            double cpu = usl == null ? Double.MAX_VALUE : (usl - mean) / (3 * sigmaW), cpl = lsl == null ? Double.MAX_VALUE : (mean - lsl) / (3 * sigmaW);
            cap.put("cpk", r4(Math.min(cpu, cpl)));
        }
        if (lsl != null && usl != null && sigmaO > 0) cap.put("pp", r4((usl - lsl) / (6 * sigmaO)));
        if (sigmaO > 0 && (lsl != null || usl != null)) {
            double ppu = usl == null ? Double.MAX_VALUE : (usl - mean) / (3 * sigmaO), ppl = lsl == null ? Double.MAX_VALUE : (mean - lsl) / (3 * sigmaO);
            cap.put("ppk", r4(Math.min(ppu, ppl)));
        }
        long outside = 0;
        for (double x : all) if ((lsl != null && x < lsl) || (usl != null && x > usl)) outside++;
        cap.put("readingsOutsideSpecification", outside); cap.put("readings", all.size());
        out.put("capability", cap);

        List<Map<String, Object>> signals = new ArrayList<>();
        RuleSet rsd = ruleSet(p);
        Set<Integer> on = rsd.rules();
        int run = rsd.run(), trend = rsd.trend(), alt = rsd.alternating();
        for (int i = 0; i < k; i++) {
            List<Integer> hit = new ArrayList<>();
            if (on.contains(1) && (xbar[i] > ucl || xbar[i] < lcl)) hit.add(1);
            if (on.contains(2) && i >= run - 1 && sameSide(xbar, xbb, i - (run - 1), i)) hit.add(2);
            if (on.contains(3) && i >= trend - 1 && monotone(xbar, i - (trend - 1), i)) hit.add(3);
            if (on.contains(4) && i >= alt - 1 && alternating(xbar, i - (alt - 1), i)) hit.add(4);
            if (on.contains(5) && i >= 2 && beyond(xbar, xbb, sigmaX, 2, i - 2, i, 2)) hit.add(5);
            if (on.contains(6) && i >= 4 && beyond(xbar, xbb, sigmaX, 1, i - 4, i, 4)) hit.add(6);
            for (int r : hit) { signals.add(Data.mapOf("chart", "XBAR", "rule", r, "point", i + 1, "sample", samples.get(i).number(), "text", ruleText(r, run, trend, alt))); ((List<String>) points.get(i).get("signals")).add("XBAR-R" + r); }
            if (on.contains(1) && (rng[i] > uclR || rng[i] < lclR)) { signals.add(Data.mapOf("chart", "R", "rule", 1, "point", i + 1, "sample", samples.get(i).number(), "text", RULE_TEXT[1])); ((List<String>) points.get(i).get("signals")).add("R-R1"); }
        }
        out.put("signals", signals);
        out.put("status", signals.isEmpty() ? "IN_CONTROL" : "SIGNALS");
        out.put("rulesActive", new ArrayList<>(on)); out.put("ruleSet", rsd.code());
        return out;
    }

    static String ruleText(int r, int run, int trend, int alt) {
        return switch (r) {
            case 2 -> run + " points in a row on one side of the centre line";
            case 3 -> trend + " points in a row steadily rising or falling";
            case 4 -> alt + " points in a row alternating up and down";
            default -> RULE_TEXT[r];
        };
    }

    private static boolean sameSide(double[] x, double c, int from, int to) {
        boolean above = x[from] > c, below = x[from] < c;
        for (int i = from; i <= to; i++) { if (x[i] > c) below = false; else if (x[i] < c) above = false; else return false; }
        return above || below;
    }

    private static boolean monotone(double[] x, int from, int to) {
        boolean up = true, down = true;
        for (int i = from + 1; i <= to; i++) { if (!(x[i] > x[i - 1])) up = false; if (!(x[i] < x[i - 1])) down = false; }
        return up || down;
    }

    private static boolean alternating(double[] x, int from, int to) {
        for (int i = from + 2; i <= to; i++) if (!((x[i] - x[i - 1]) * (x[i - 1] - x[i - 2]) < 0)) return false;
        return to - from >= 2 && (x[from + 1] - x[from]) != 0;
    }

    /** At least {@code need} of the points from..to beyond {@code z} sigma on the same side; the newest point must be one of them. */
    private static boolean beyond(double[] x, double c, double sigma, int z, int from, int to, int need) {
        if (sigma <= 0) return false;
        for (int side = -1; side <= 1; side += 2) {
            int cnt = 0;
            for (int i = from; i <= to; i++) if (side * (x[i] - c) > z * sigma) cnt++;
            if (cnt >= need && side * (x[to] - c) > z * sigma) return true;
        }
        return false;
    }

    /** One line per active parameter: latest subgroup count, Cpk and signal status. */
    public List<Map<String, Object>> overview() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc p : store().list(RecordStore.Query.of(QmDocTypes.SPCPARAM).limit(5000))) {
            Map<String, Object> c;
            try { c = chart(p.number()); }
            catch (PlatformException.Invalid e) { out.add(Data.mapOf("parameter", p.number(), "name", Data.str(p.data(), "name"), "status", p.status(), "subgroups", 0, "chartStatus", "CONFIG_ERROR", "message", e.getMessage(), "signals", 0)); continue; }
            Map<String, Object> cap = c.get("capability") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
            out.add(Data.mapOf("parameter", p.number(), "name", Data.str(p.data(), "name"), "status", p.status(), "subgroups", c.get("subgroups"), "chartStatus", c.get("status"), "cp", cap.get("cp"), "cpk", cap.get("cpk"), "signals", ((List<?>) c.get("signals")).size()));
        }
        return out;
    }
}
