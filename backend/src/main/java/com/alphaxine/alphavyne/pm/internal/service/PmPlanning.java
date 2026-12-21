package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Scheduling logic of preventive maintenance (PM-002): maintenance strategies with packages of different cycles (the call of a plan is the package whose cycle divides the
 * elapsed cycles, the largest one winning, as in SAP strategy plans), usage-based forecasting of meter plans from the equipment's own meter history, a scheduling horizon with
 * optional weekend skipping, and the preview of the coming calls. Pure store logic: no document engine, so the document hooks may use it.
 */
@Service
public class PmPlanning {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public PmPlanning(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    RecordStore store() { return stores.of("pm"); }

    public record Pkg(String code, String name, long cycleMilli, String checklist, String material, long qtyMilli, String uom) {}

    public record Strategy(String number, String basis, List<Pkg> packages) {
        public long baseMilli() { return packages.get(0).cycleMilli(); }
    }

    // ---- strategies ------------------------------------------------------------------------------------------------------------------------

    public Doc strategyBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        List<Map<String, Object>> lines = Data.lines(d.data());
        long base = Long.MAX_VALUE;
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            long c = Qty.milli(l.get("cycle"));
            if (c <= 0) errors.add("Line " + i + ": the cycle must be positive.");
            else base = Math.min(base, c);
            if (!codes.add(Data.str(l, "code"))) errors.add("Line " + i + ": package code " + Data.str(l, "code") + " is used twice.");
            if (l.get("material") != null && (l.get("qty") == null || Qty.milli(l.get("qty")) <= 0)) errors.add("Line " + i + ": a spare part needs a positive quantity.");
            l.put("cycleMilli", c);
        }
        if (lines.isEmpty()) errors.add("Add at least one package.");
        if (errors.isEmpty()) {
            for (Map<String, Object> l : lines) if (Data.lng(l, "cycleMilli") % base != 0) errors.add("Package " + Data.str(l, "code") + ": the cycle must be a multiple of the smallest cycle (" + Qty.text(base) + "), so that the packages nest.");
            if ("DAYS".equals(Data.str(d.data(), "basis")) && base % 1000 != 0) errors.add("Day cycles must be whole days.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines);
        return d.withData(m);
    }

    public Strategy strategy(String number) {
        Doc s = store().find(PmDocTypes.STRATEGY, number).orElseThrow(() -> new PlatformException.Invalid("Maintenance strategy " + number + " does not exist."));
        List<Pkg> pk = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data()))
            pk.add(new Pkg(Data.str(l, "code"), Data.str(l, "name"), Qty.milli(l.get("cycle")), Data.str(l, "checklist"), Data.str(l, "material"), l.get("qty") == null ? 0 : Qty.milli(l.get("qty")), Data.str(l, "uom")));
        pk.sort(Comparator.comparingLong(Pkg::cycleMilli));
        if (!"ACTIVE".equals(s.status())) throw new PlatformException.Invalid("Maintenance strategy " + number + " is " + s.status() + "; only an active strategy can be used by a plan.");
        return new Strategy(number, Data.str(s.data(), "basis"), pk);
    }

    /** Packages that fall due at the given call (1, 2, 3...): those whose cycle divides call x smallest cycle. The last one is the largest. */
    public List<Pkg> packagesAt(Strategy s, long call) {
        List<Pkg> out = new ArrayList<>();
        long offset = call * s.baseMilli();
        for (Pkg p : s.packages()) if (offset % p.cycleMilli() == 0) out.add(p);
        return out;
    }

    private String label(Strategy s, long call) { List<Pkg> p = packagesAt(s, call); return p.isEmpty() ? null : p.get(p.size() - 1).name(); }

    /** Fills the interval from the strategy and the name of the next call's package; a plan without a strategy is returned unchanged. */
    public Doc applyStrategy(Doc d) {
        String st = Data.str(d.data(), "strategy");
        if (st == null) return d;
        Strategy s = strategy(st);
        String kind = Data.str(d.data(), "kind");
        if (("CALENDAR".equals(kind)) != ("DAYS".equals(s.basis()))) throw new PlatformException.Invalid("Strategy " + st + " repeats every " + (s.basis().equals("DAYS") ? "N days: use a calendar plan" : "N meter units: use a meter plan") + ".");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if ("CALENDAR".equals(kind)) m.put("intervalDays", s.baseMilli() / 1000); else m.put("intervalMeter", Qty.of(s.baseMilli()));
        long call = Data.lng(d.data(), "callNo");
        m.put("callNo", call); m.put("nextPackage", label(s, call + 1));
        return d.withData(m);
    }

    /** Plan data after a completed call: the call counter and the next package advance. */
    public Map<String, Object> afterCall(Doc plan) {
        Map<String, Object> m = new LinkedHashMap<>(plan.data());
        String st = Data.str(plan.data(), "strategy");
        if (st == null) return m;
        long call = Data.lng(plan.data(), "callNo") + 1;
        m.put("callNo", call);
        try { m.put("nextPackage", label(strategy(st), call + 1)); } catch (PlatformException e) { m.put("nextPackage", null); }
        return m;
    }

    /** What the next call of a plan involves: its number, the package name, the checklist (every package due at the call, smallest first) and the spares (the plan's own plus those of the packages). */
    public record Call(long callNo, String packageName, List<String> packageCodes, String checklist, List<Map<String, Object>> spares) {}

    public Call nextCall(Doc plan) {
        long call = Data.lng(plan.data(), "callNo") + 1;
        List<Map<String, Object>> spares = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(plan.data())) spares.add(Data.mapOf("material", Data.str(l, "material"), "qty", l.get("qty"), "uom", Data.str(l, "uom")));
        String st = Data.str(plan.data(), "strategy");
        if (st == null) return new Call(call, null, List.of(), null, spares);
        Strategy s = strategy(st);
        List<Pkg> pk = packagesAt(s, call);
        List<String> steps = new ArrayList<>();
        for (Pkg p : pk) {
            if (p.checklist() != null) for (String x : p.checklist().split(";")) if (!x.isBlank()) steps.add(x.trim());
            if (p.material() != null) {
                Map<String, Object> hit = spares.stream().filter(x -> p.material().equals(x.get("material")) && java.util.Objects.equals(p.uom(), x.get("uom"))).findFirst().orElse(null);
                if (hit == null) spares.add(Data.mapOf("material", p.material(), "qty", Qty.of(p.qtyMilli()), "uom", p.uom()));
                else hit.put("qty", Qty.of(Qty.milli(hit.get("qty")) + p.qtyMilli()));
            }
        }
        return new Call(call, pk.isEmpty() ? null : pk.get(pk.size() - 1).name(), pk.stream().map(Pkg::code).toList(), steps.isEmpty() ? null : String.join("\n", steps), spares);
    }

    // ---- usage ------------------------------------------------------------------------------------------------------------------------------

    /** Meter units per day over the configured window, from the readings recorded on the equipment; null when fewer than two readings on different days exist. */
    public Double usagePerDayMilli(Doc eq) {
        long window = Math.max(7, config.number(PmModuleConfig.Keys.USAGE_WINDOW_DAYS, null));
        LocalDate today = LocalDate.now(clock), from = today.minusDays(window);
        LocalDate d0 = null, d1 = null; long r0 = 0, r1 = 0;
        if (eq.data().get("meterHistory") instanceof List<?> h) for (Object o : h) if (o instanceof Map<?, ?> e) {
            LocalDate d = LocalDate.parse(String.valueOf(e.get("date")));
            long r = Data.lng(Data.mapOf("v", e.get("readingMilli")), "v");
            if (d.isBefore(from)) continue;
            if (d0 == null || d.isBefore(d0) || (d.equals(d0) && r < r0)) { d0 = d; r0 = r; }
            if (d1 == null || d.isAfter(d1) || (d.equals(d1) && r > r1)) { d1 = d; r1 = r; }
        }
        if (d0 == null || d1 == null || !d1.isAfter(d0)) return null;
        return (double) (r1 - r0) / ChronoUnit.DAYS.between(d0, d1);
    }

    /** Date a meter plan falls due: today when it is due already, otherwise from the usage rate; null without a usable rate. */
    public LocalDate forecastDue(Doc plan, Doc eq) {
        long cur = Data.lng(eq.data(), "meterMilli"), next = Data.lng(plan.data(), "nextDueMeterMilli");
        LocalDate today = LocalDate.now(clock);
        if (cur >= next) return today;
        Double u = usagePerDayMilli(eq);
        if (u == null || u <= 0) return null;
        return today.plusDays((long) Math.ceil((next - cur) / u));
    }

    private com.alphaxine.alphavyne.platform.calendar.api.HolidayCalendar holidays;

    /** Wave W4 (PM-R17): the shared calendar whose holidays move a date; optional. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHolidays(com.alphaxine.alphavyne.platform.calendar.api.HolidayCalendar holidays) { this.holidays = holidays; }

    public LocalDate adjust(LocalDate d) {
        boolean weekends = config.bool(PmModuleConfig.Keys.SKIP_WEEKENDS, null);
        String cal = config.string(com.alphaxine.alphavyne.pm.api.PmW4.CFG_CALENDAR, null);
        java.util.Set<LocalDate> off = cal == null || cal.isBlank() ? java.util.Set.of() : holidayDates(cal, d);
        if (!weekends && off.isEmpty()) return d;
        for (int i = 0; i < 60; i++) {
            boolean weekend = weekends && (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY);
            if (!weekend && !off.contains(d)) return d;
            d = d.plusDays(1);
        }
        return d;
    }

    /** Holidays of the configured calendar around the date; fails closed (a missing calendar or reader is refused, never ignored). */
    private java.util.Set<LocalDate> holidayDates(String cal, LocalDate d) {
        if (holidays == null) throw new PlatformException.Conflict("Scheduling calendar " + cal + " is configured but no calendar service is available.");
        return holidays.holidayDates(cal, d, d.plusDays(60));
    }

    public long horizonDays() { return Math.max(0, config.number(PmModuleConfig.Keys.SCHEDULE_HORIZON_DAYS, null)); }

    // ---- due plans and the preview ----------------------------------------------------------------------------------------------------------

    private Optional<Doc> equipment(String n) { return store().find(PmDocTypes.EQUIPMENT, n); }

    /** The date a plan falls due on or before the horizon, or empty. Calendar plans by date, meter plans by meter or by the usage forecast. */
    public Optional<LocalDate> dueWithin(Doc plan, LocalDate asOf, long horizonDays) {
        Doc eq = equipment(Data.str(plan.data(), "equipment")).orElse(null);
        if (eq == null || !"ACTIVE".equals(eq.status())) return Optional.empty();
        LocalDate until = asOf.plusDays(horizonDays);
        if ("CALENDAR".equals(Data.str(plan.data(), "kind"))) {
            LocalDate due = LocalDate.parse(Data.str(plan.data(), "nextDueDate"));
            return due.isAfter(until) ? Optional.empty() : Optional.of(due);
        }
        if (Data.lng(eq.data(), "meterMilli") >= Data.lng(plan.data(), "nextDueMeterMilli")) return Optional.of(asOf);
        if (horizonDays <= 0) return Optional.empty();
        LocalDate f = forecastDue(plan, eq);
        return f != null && !f.isAfter(until) ? Optional.of(f) : Optional.empty();
    }

    /** The coming calls of every active plan inside the horizon: due date (weekend-adjusted when configured), package, and whether the date is a usage forecast. */
    public List<Map<String, Object>> preview(LocalDate asOf, long horizonDays) {
        LocalDate until = asOf.plusDays(horizonDays);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc p : store().list(RecordStore.Query.of(PmDocTypes.PLAN).status("ACTIVE").limit(5000))) {
            Doc eq = equipment(Data.str(p.data(), "equipment")).orElse(null);
            if (eq == null || !"ACTIVE".equals(eq.status())) continue;
            Strategy s = Data.str(p.data(), "strategy") == null ? null : safeStrategy(Data.str(p.data(), "strategy"));
            long call = Data.lng(p.data(), "callNo");
            if ("CALENDAR".equals(Data.str(p.data(), "kind"))) {
                LocalDate due = LocalDate.parse(Data.str(p.data(), "nextDueDate"));
                for (int k = 0; k < 24 && !due.isAfter(until); k++) {
                    out.add(row(p, eq, call + 1 + k, adjust(due.isBefore(asOf) ? asOf : due), due, s, false, null));
                    due = due.plusDays(Math.max(1, Data.lng(p.data(), "intervalDays")));
                }
            } else {
                long next = Data.lng(p.data(), "nextDueMeterMilli"), iv = Math.max(1, Qty.milli(p.data().get("intervalMeter"))), cur = Data.lng(eq.data(), "meterMilli");
                Double u = usagePerDayMilli(eq);
                for (int k = 0; k < 24; k++) {
                    LocalDate when = cur >= next ? asOf : u == null || u <= 0 ? null : asOf.plusDays((long) Math.ceil((next - cur) / u));
                    if (when == null || when.isAfter(until)) break;
                    out.add(row(p, eq, call + 1 + k, adjust(when), when, s, cur < next, next));
                    next += iv;
                }
            }
        }
        out.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("due"))).thenComparing(r -> String.valueOf(r.get("plan"))));
        return out;
    }

    private Strategy safeStrategy(String n) { try { return strategy(n); } catch (PlatformException e) { return null; } }

    private Map<String, Object> row(Doc p, Doc eq, long call, LocalDate due, LocalDate exact, Strategy s, boolean forecast, Long meter) {
        List<Pkg> pk = s == null ? List.of() : packagesAt(s, call);
        return Data.mapOf("plan", p.number(), "equipment", eq.number(), "equipmentName", Data.str(eq.data(), "name"), "task", Data.str(p.data(), "description"), "call", call, "due", due.toString(), "exactDue", exact.toString(),
                "dueMeterMilli", meter, "forecast", forecast, "package", pk.isEmpty() ? null : pk.get(pk.size() - 1).name(), "packages", pk.stream().map(Pkg::code).toList());
    }
}
