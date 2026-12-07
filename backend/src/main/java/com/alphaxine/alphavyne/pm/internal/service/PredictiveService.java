package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.pm.api.FailurePredictionProvider;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Predictive maintenance on sensor readings (PM-003). Readings (vibration, temperature, load, anything with a sensor profile) are pushed in through {@link #ingest}; this is the only
 * way in, so protocol adapters (MQTT, OPC UA, a historian) sit outside and call it. Each equipment and measure has a sensor profile (warn and alarm level, trend window and slope).
 * Rules: ALARM (latest at or above the alarm level), WARN, TREND (least-squares slope over the last N readings at or above the profile's slope per day), and the ML provider's failure
 * probability (config {@code pm.predictive.provider}, alert at {@code pm.predictive.probability_alert_bp}). A rule that fires raises one maintenance notification of type REQUEST
 * (never BREAKDOWN, so reliability figures are not distorted); an equal or higher open alert for the same equipment and measure is not raised again. Statistics use doubles for display only.
 */
@Service
public class PredictiveService {
    public record Reading(String equipment, String measure, String value, String at, String source) {}

    private static final Map<String, Integer> RANK = Map.of("ALARM", 4, "WARN", 3, "TREND", 2, "PREDICTED", 2);

    private final RecordStores stores;
    private final ConfigApi config;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;
    private final List<FailurePredictionProvider> providers;

    public PredictiveService(RecordStores stores, ConfigApi config, NumberingApi numbering, AuditLog audit, Clock clock, List<FailurePredictionProvider> providers) {
        this.stores = stores; this.config = config; this.numbering = numbering; this.audit = audit; this.clock = clock; this.providers = providers;
    }

    private RecordStore store() { return stores.of("pm"); }

    public Doc profileBeforeSave(Doc d) {
        Doc eq = store().find(PmDocTypes.EQUIPMENT, Data.str(d.data(), "equipment")).orElseThrow(() -> new PlatformException.Invalid("Equipment not found."));
        List<String> errors = new ArrayList<>();
        long warn = Qty.milli(d.data().get("warnAbove")), alarm = Qty.milli(d.data().get("alarmAbove"));
        if (alarm <= 0) errors.add("The alarm level must be above zero.");
        if (warn <= 0 || warn >= alarm) errors.add("The warning level must be above zero and below the alarm level.");
        if (d.data().get("trendWindow") != null && Data.lng(d.data(), "trendWindow") < 3) errors.add("The trend window needs at least 3 readings.");
        for (Doc o : store().list(RecordStore.Query.of(PmDocTypes.SENSORPROFILE).status("ACTIVE").limit(100000)))
            if (!o.number().equals(d.number()) && o.data().get("equipment").equals(d.data().get("equipment")) && String.valueOf(Data.str(o.data(), "measure")).equalsIgnoreCase(Data.str(d.data(), "measure")) && "ACTIVE".equals(d.status()))
                errors.add("Equipment " + eq.number() + " already has an active profile for " + Data.str(d.data(), "measure") + " (" + o.number() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private List<Doc> activeProfiles() { return store().list(RecordStore.Query.of(PmDocTypes.SENSORPROFILE).status("ACTIVE").limit(100000)); }

    private static Doc profileFor(List<Doc> profiles, String equipment, String measure) {
        return profiles.stream().filter(p -> equipment.equals(Data.str(p.data(), "equipment")) && measure.equalsIgnoreCase(Data.str(p.data(), "measure"))).findFirst().orElse(null);
    }

    /** Stores the readings (idempotent per equipment, measure and time) and evaluates every touched profile. */
    public Map<String, Object> ingest(List<Reading> in, String by) {
        if (in == null || in.isEmpty()) throw new PlatformException.Invalid("Send at least one reading.");
        if (in.size() > 5000) throw new PlatformException.Invalid("Send at most 5000 readings per call.");
        List<Doc> profiles = activeProfiles();
        Set<String> seen = new HashSet<>();
        for (Doc r : store().list(RecordStore.Query.of(PmDocTypes.SENSORREADING).limit(1000000))) seen.add(Data.str(r.data(), "equipment") + "|" + Data.str(r.data(), "measure").toUpperCase() + "|" + Data.str(r.data(), "readingAt"));
        Instant now = Instant.now(clock);
        int accepted = 0, duplicates = 0;
        List<Map<String, Object>> rejected = new ArrayList<>();
        Set<String> touched = new LinkedHashSet<>();
        for (int i = 0; i < in.size(); i++) {
            Reading r = in.get(i);
            String why = null;
            Instant at = null;
            BigDecimal v = null;
            Doc eq = r.equipment() == null ? null : store().find(PmDocTypes.EQUIPMENT, r.equipment()).orElse(null);
            try { at = Instant.parse(r.at()); } catch (DateTimeParseException | NullPointerException e) { why = "The time must look like 2026-11-25T10:15:00Z."; }
            try { v = new BigDecimal(r.value().trim()); } catch (RuntimeException e) { if (why == null) why = "The value is not a number."; }
            if (why == null && (eq == null || !"ACTIVE".equals(eq.status()))) why = "Equipment " + r.equipment() + " is unknown or out of service.";
            if (why == null && (r.measure() == null || profileFor(profiles, r.equipment(), r.measure()) == null)) why = "No active sensor profile for " + r.equipment() + " / " + r.measure() + ".";
            if (why == null && at.isAfter(now.plus(Duration.ofMinutes(10)))) why = "The reading is dated in the future.";
            if (why != null) { rejected.add(Data.mapOf("index", (long) i, "reason", why)); continue; }
            String key = r.equipment() + "|" + r.measure().toUpperCase() + "|" + at;
            if (!seen.add(key)) { duplicates++; continue; }
            Map<String, Object> data = Data.mapOf("equipment", r.equipment(), "measure", profileFor(profiles, r.equipment(), r.measure()).data().get("measure"), "value", Qty.of(v.movePointRight(3).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()), "readingAt", at.toString(), "source", r.source() == null ? "api" : r.source());
            store().insert(new Doc(0, PmDocTypes.SENSORREADING, numbering.next("PM_" + PmDocTypes.SENSORREADING, "*", 0), null, "RECORDED", null, null, null, 0, data, by, now, by, now, 0));
            accepted++;
            touched.add(r.equipment() + "|" + r.measure().toUpperCase());
        }
        List<String> raised = new ArrayList<>();
        for (String t : touched) {
            String[] p = t.split("\\|", 2);
            Doc prof = profileFor(profiles, p[0], p[1]);
            Evaluation ev = evaluate(prof);
            String n = raise(prof, ev, by);
            if (n != null) raised.add(n);
        }
        return Data.mapOf("accepted", (long) accepted, "duplicates", (long) duplicates, "rejected", rejected, "notifications", raised);
    }

    public record Evaluation(Double latest, String latestAt, String state, Double slopePerDay, Double daysToAlarm, int probabilityBp, int horizonDays, String rationale, String level, long readings) {}

    private List<FailurePredictionProvider.Point> series(Doc profile) {
        List<Doc> rs = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(PmDocTypes.SENSORREADING).limit(1000000)))
            if (Data.str(profile.data(), "equipment").equals(Data.str(r.data(), "equipment")) && Data.str(profile.data(), "measure").equalsIgnoreCase(Data.str(r.data(), "measure"))) rs.add(r);
        rs.sort(Comparator.comparing((Doc r) -> Instant.parse(Data.str(r.data(), "readingAt"))).thenComparing(Doc::number));
        List<FailurePredictionProvider.Point> out = new ArrayList<>();
        for (Doc r : rs) out.add(new FailurePredictionProvider.Point(Instant.parse(Data.str(r.data(), "readingAt")), Qty.milli(r.data().get("value")) / 1000.0));
        return out;
    }

    static Double slopePerDay(List<FailurePredictionProvider.Point> s, int window) {
        List<FailurePredictionProvider.Point> w = s.subList(Math.max(0, s.size() - window), s.size());
        if (w.size() < 3) return null;
        double t0 = w.get(0).at().getEpochSecond(), sx = 0, sy = 0, sxx = 0, sxy = 0;
        int n = w.size();
        for (var p : w) { double x = (p.at().getEpochSecond() - t0) / 86400.0; sx += x; sy += p.value(); sxx += x * x; sxy += x * p.value(); }
        double den = n * sxx - sx * sx;
        return den == 0 ? null : (n * sxy - sx * sy) / den;
    }

    private FailurePredictionProvider provider() {
        String id = config.string(PmModuleConfig.Keys.PREDICTIVE_PROVIDER, null);
        return providers.stream().filter(p -> p.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No prediction provider '" + id + "' is installed (config " + PmModuleConfig.Keys.PREDICTIVE_PROVIDER + ")."));
    }

    public Evaluation evaluate(Doc profile) {
        List<FailurePredictionProvider.Point> s = series(profile);
        if (s.isEmpty()) return new Evaluation(null, null, "NO_DATA", null, null, 0, 30, "No readings yet.", null, 0);
        double warn = Qty.milli(profile.data().get("warnAbove")) / 1000.0, alarm = Qty.milli(profile.data().get("alarmAbove")) / 1000.0;
        int window = profile.data().get("trendWindow") == null ? 5 : (int) Data.lng(profile.data(), "trendWindow");
        double latest = s.get(s.size() - 1).value();
        Double slope = slopePerDay(s, window);
        double limit = profile.data().get("trendSlopePerDay") == null ? Double.NaN : Qty.milli(profile.data().get("trendSlopePerDay")) / 1000.0;
        String state = latest >= alarm ? "ALARM" : latest >= warn ? "WARN" : slope != null && !Double.isNaN(limit) && slope >= limit ? "TREND" : "NORMAL";
        Double days = slope != null && slope > 0 && latest < alarm ? (alarm - latest) / slope : null;
        FailurePredictionProvider.Prediction pr = new FailurePredictionProvider.Prediction(0, 30, "Model scoring is switched off.", null);
        if (config.bool(PmModuleConfig.Keys.PREDICTIVE_USE_MODEL, null)) pr = provider().predict(new FailurePredictionProvider.Context(Data.str(profile.data(), "equipment"), Data.str(profile.data(), "measure"), Data.str(profile.data(), "unit"), warn, alarm, s));
        String level = RANK.containsKey(state) ? state : null;
        if (pr.probabilityBp() >= config.number(PmModuleConfig.Keys.PREDICTIVE_ALERT_BP, null) && (level == null)) level = "PREDICTED";
        return new Evaluation(latest, s.get(s.size() - 1).at().toString(), state, slope, days, pr.probabilityBp(), pr.horizonDays(), pr.rationale(), level, s.size());
    }

    private String raise(Doc prof, Evaluation ev, String by) {
        if (ev.level() == null) return null;
        String eq = Data.str(prof.data(), "equipment"), measure = Data.str(prof.data(), "measure");
        for (Doc n : store().list(RecordStore.Query.of(PmDocTypes.NOTIFICATION).limit(100000))) {
            if (!("OPEN".equals(n.status()) || "ORDERED".equals(n.status())) || !"PREDICTIVE".equals(Data.str(n.data(), "source")) || !eq.equals(Data.str(n.data(), "equipment"))) continue;
            String[] k = String.valueOf(Data.str(n.data(), "alertKey")).split("\\|");
            if (k.length == 3 && k[1].equalsIgnoreCase(measure) && RANK.getOrDefault(k[2], 0) >= RANK.get(ev.level())) return null;
        }
        String unit = Data.str(prof.data(), "unit") == null ? "" : " " + Data.str(prof.data(), "unit");
        String evidence = measure + " latest " + round(ev.latest()) + unit + " at " + ev.latestAt() + " (warn " + Qty.text(Qty.milli(prof.data().get("warnAbove"))) + ", alarm " + Qty.text(Qty.milli(prof.data().get("alarmAbove"))) + "); "
                + (ev.slopePerDay() == null ? "no trend yet" : "trend " + round(ev.slopePerDay()) + unit + "/day") + (ev.daysToAlarm() == null ? "" : ", about " + round(ev.daysToAlarm()) + " days to the alarm level") + "; model " + ev.probabilityBp() / 100.0 + " % within " + ev.horizonDays() + " days (" + ev.rationale() + ").";
        Instant at = Instant.now(clock);
        Map<String, Object> d = Data.mapOf("equipment", eq, "type", "REQUEST", "description", "Predictive alert (" + ev.level() + "): " + measure + " on " + eq + ". " + evidence, "priority", "ALARM".equals(ev.level()) ? "URGENT" : "WARN".equals(ev.level()) ? "HIGH" : "NORMAL",
                "reportedBy", "predictive-maintenance", "source", "PREDICTIVE", "alertKey", eq + "|" + measure + "|" + ev.level(), "evidence", evidence, "profile", prof.number(), "predictedProbabilityBp", (long) ev.probabilityBp());
        Doc n = store().insert(new Doc(0, PmDocTypes.NOTIFICATION, numbering.next("PM_" + PmDocTypes.NOTIFICATION, "*", 0), null, "OPEN", null, null, null, 0, d, by, at, by, at, 0));
        audit.record(AuditEvent.of(by, "pm", PmDocTypes.NOTIFICATION + "_CREATED", "PM_" + PmDocTypes.NOTIFICATION, n.number()).withAfter(Data.mapOf("number", n.number(), "status", "OPEN")).withDetail("Predictive alert " + ev.level() + " from " + prof.number()));
        return n.number();
    }

    private static String round(Double v) { return v == null ? "-" : String.valueOf(Math.round(v * 1000) / 1000.0); }

    /** One row per active sensor profile: latest reading, state, trend and model probability. */
    public Map<String, Object> status(String equipment) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Long> counts = new java.util.TreeMap<>();
        for (Doc p : activeProfiles()) {
            if (equipment != null && !equipment.isBlank() && !equipment.equals(Data.str(p.data(), "equipment"))) continue;
            Evaluation ev = evaluate(p);
            counts.merge(ev.state(), 1L, Long::sum);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("profile", p.number()); r.put("equipment", Data.str(p.data(), "equipment")); r.put("measure", Data.str(p.data(), "measure")); r.put("unit", Data.str(p.data(), "unit"));
            r.put("warn", Qty.text(Qty.milli(p.data().get("warnAbove")))); r.put("alarm", Qty.text(Qty.milli(p.data().get("alarmAbove"))));
            r.put("latest", ev.latest()); r.put("latestAt", ev.latestAt()); r.put("state", ev.state()); r.put("slopePerDay", ev.slopePerDay() == null ? null : Math.round(ev.slopePerDay() * 1000) / 1000.0);
            r.put("daysToAlarm", ev.daysToAlarm() == null ? null : Math.round(ev.daysToAlarm() * 10) / 10.0); r.put("probabilityBp", (long) ev.probabilityBp()); r.put("rationale", ev.rationale()); r.put("readings", ev.readings());
            rows.add(r);
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> -RANK.getOrDefault(String.valueOf(r.get("state")), 0)).thenComparing(r -> String.valueOf(r.get("equipment"))));
        return Data.mapOf("rows", rows, "counts", new LinkedHashMap<>(counts), "provider", provider().id());
    }
}
