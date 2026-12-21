package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import org.springframework.transaction.annotation.Transactional;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.plm.api.PlmApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpConfigKeys;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Comparator;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;

/**
 * Finite-capacity forward scheduling (PP-lead-time and capacity). Each operation of a production order books its minutes (milli-minutes internally) on the days of its
 * work centre that still have free capacity; operations follow each other in routing order. The working calendar is Monday to Friday (a planning simplification, not a
 * statutory calendar); daily capacity is the work centre's hours per day (config default when not set). Orders booked earlier take capacity first.
 */
@Service
public class SchedulingService {
    private final RecordStores stores;
    private final PlmApi plm;
    private final ConfigApi config;
    private final Clock clock;
    private final CalendarService calendars;

    public SchedulingService(RecordStores stores, PlmApi plm, ConfigApi config, Clock clock) {
        this.stores = stores;
        this.plm = plm;
        this.config = config;
        this.clock = clock;
        this.calendars = new CalendarService(stores, config);
    }

    RecordStore store() { return stores.of("pp"); }

    public PlantCalendar calendar(String plant) { return calendars.of(plant); }

    public record OpSlot(long no, String workCentre, long minutesMilli, LocalDate start, LocalDate end, List<Map<String, Object>> bookings) {}

    public record Plan(List<OpSlot> ops, LocalDate start, LocalDate finish, long leadDays) {}

    /** Monday to Friday without holidays: kept for callers that have no plant at hand. */
    static LocalDate workday(LocalDate d) { return PlantCalendar.WEEKDAYS.workday(d); }

    static LocalDate nextWorkday(LocalDate d) { return PlantCalendar.WEEKDAYS.nextWorkday(d); }

    private record Res(String code, String type, long capMilli) {}

    private record Req(String resource, long ratioPct) {}

    private long capacityMilli(String wc, Map<String, Long> hours) {
        long h = hours.getOrDefault(wc, 0L);
        if (h <= 0) h = Math.max(1, config.number(PpConfigKeys.DEFAULT_HOURS, null) <= 0 ? 8 : config.number(PpConfigKeys.DEFAULT_HOURS, null));
        return h * 60_000L;
    }

    private Map<String, Long> hoursByCentre(String plant) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (PlmApi.WorkCentre w : plm.workCentres(plant)) m.put(w.code(), w.hoursPerDay());
        return m;
    }

    /** Labour pools and tools of the plant (reference data PP_RESOURCE). */
    private Map<String, Res> resources(String plant) {
        Map<String, Res> out = new LinkedHashMap<>();
        for (Doc d : store().list(RecordStore.Query.of("ref." + PpDocTypes.PP_RESOURCE).limit(5000))) {
            if (!"ACTIVE".equals(d.status()) || !plant.equals(Data.str(d.data(), "plant"))) continue;
            long h = d.data().get("hoursPerDay") == null ? 0 : Data.lng(d.data(), "hoursPerDay");
            if (h > 0) out.put(d.number(), new Res(d.number(), Data.str(d.data(), "type"), h * 60_000L));
        }
        return out;
    }

    /** What each work centre needs besides its own capacity (reference data WC_RESOURCE), limited to resources that exist in the plant. */
    private Map<String, List<Req>> requirements(Map<String, Res> res) {
        Map<String, List<Req>> out = new LinkedHashMap<>();
        if (res.isEmpty()) return out;
        for (Doc d : store().list(RecordStore.Query.of("ref." + PpDocTypes.WC_RESOURCE).limit(5000))) {
            String r = Data.str(d.data(), "resource"), wc = Data.str(d.data(), "workCentre");
            if (!"ACTIVE".equals(d.status()) || r == null || wc == null || !res.containsKey(r)) continue;
            long pct = d.data().get("ratioPct") == null ? 100 : Math.max(1, Math.min(100, Data.lng(d.data(), "ratioPct")));
            out.computeIfAbsent(wc, k -> new ArrayList<>()).add(new Req(r, pct));
        }
        return out;
    }

    private static boolean scheduled(Doc o) { return List.of("CREATED", "RELEASED", "IN_PROGRESS").contains(o.status()); }

    /** Booked milli-minutes per work centre ("WC|date") and per labour pool or tool ("res:CODE|date") by every scheduled open order except those in {@code except}. */
    Map<String, Long> load(String plant, Set<String> except) {
        Map<String, Long> load = new LinkedHashMap<>();
        for (Doc o : store().list(RecordStore.Query.of(PpDocTypes.PRODORDER).data("plant", plant).limit(100000))) {
            if (except.contains(o.number()) || !scheduled(o)) continue;
            for (Map<String, Object> op : Data.lines(Map.of("lines", o.data().get("operations") == null ? List.of() : o.data().get("operations")))) {
                Object b = op.get("bookings");
                if (b instanceof List<?> bl) for (Object x : bl) if (x instanceof Map<?, ?> bm) {
                    load.merge(op.get("workCentre") + "|" + bm.get("date"), Data.lng(Data.mapOf("v", bm.get("minutesMilli")), "v"), Long::sum);
                    if (bm.get("resources") instanceof Map<?, ?> rm) for (Map.Entry<?, ?> r : rm.entrySet()) load.merge("res:" + r.getKey() + "|" + bm.get("date"), Data.lng(Data.mapOf("v", r.getValue()), "v"), Long::sum);
                }
            }
        }
        return load;
    }

    Map<String, Long> load(String plant, String except) { return load(plant, except == null ? Set.of() : Set.of(except)); }

    private static void addBookings(Map<String, Long> load, Plan plan) {
        for (OpSlot s : plan.ops()) for (Map<String, Object> b : s.bookings()) {
            load.merge(s.workCentre() + "|" + b.get("date"), Data.lng(Data.mapOf("v", b.get("minutesMilli")), "v"), Long::sum);
            if (b.get("resources") instanceof Map<?, ?> rm) for (Map.Entry<?, ?> r : rm.entrySet()) load.merge("res:" + r.getKey() + "|" + b.get("date"), Data.lng(Data.mapOf("v", r.getValue()), "v"), Long::sum);
        }
    }

    /** Most minutes that can be booked on {@code date} at the work centre: its own free capacity and, per needed labour pool or tool, the free share of that resource. */
    private long freeOn(String wc, LocalDate date, long cap, Map<String, Long> work, Map<String, Res> res, Map<String, List<Req>> reqs) {
        long free = cap - work.getOrDefault(wc + "|" + date, 0L);
        for (Req r : reqs.getOrDefault(wc, List.of())) {
            Res rs = res.get(r.resource());
            long rfree = rs.capMilli() - work.getOrDefault("res:" + r.resource() + "|" + date, 0L);
            free = Math.min(free, Math.max(0, rfree) * 100 / r.ratioPct());
        }
        return free;
    }

    private Map<String, Object> book(String wc, LocalDate date, long take, Map<String, Long> work, Map<String, List<Req>> reqs) {
        work.merge(wc + "|" + date, take, Long::sum);
        Map<String, Object> b = Data.mapOf("date", date.toString(), "minutesMilli", take);
        Map<String, Object> rm = new LinkedHashMap<>();
        for (Req r : reqs.getOrDefault(wc, List.of())) {
            long t = (take * r.ratioPct() + 99) / 100;
            work.merge("res:" + r.resource() + "|" + date, t, Long::sum);
            rm.merge(r.resource(), t, (a, c) -> (Long) a + (Long) c);
        }
        if (!rm.isEmpty()) b.put("resources", rm);
        return b;
    }

    /** Books the operations forward from {@code start} against the given load (the load is copied; the booking is only in the returned plan). */
    Plan schedule(List<Map<String, Object>> ops, String plant, LocalDate start, Map<String, Long> load) {
        PlantCalendar cal = calendar(plant);
        Map<String, Long> hours = hoursByCentre(plant);
        Map<String, Res> res = resources(plant);
        Map<String, List<Req>> reqs = requirements(res);
        CapacityProfiles prof = new CapacityProfiles(stores, config, plant);
        Map<String, Long> work = new LinkedHashMap<>(load);
        long queue = Math.max(0, config.number(PpConfigKeys.QUEUE_DAYS, null));
        LocalDate cursor = cal.workday(start);
        List<OpSlot> out = new ArrayList<>();
        LocalDate first = null, last = cursor;
        for (Map<String, Object> op : ops) {
            String wc = Data.str(op, "workCentre");
            long need = Data.lng(op, "plannedMinutesMilli"), cap = capacityMilli(wc, hours);
            LocalDate date = cursor, opStart = null, opEnd = cursor;
            List<Map<String, Object>> bookings = new ArrayList<>();
            if (need <= 0) opStart = date;
            int guard = 0;
            while (need > 0) {
                if (++guard > 3650) throw new PlatformException.Invalid("Work centre " + wc + " has no capacity in the next ten years; check its hours per day, its labour pools and tools.");
                long free = freeOn(wc, date, prof.cap(wc, date, cap), work, res, reqs);
                if (free <= 0) { date = cal.nextWorkday(date); continue; }
                long take = Math.min(free, need);
                bookings.add(book(wc, date, take, work, reqs));
                if (opStart == null) opStart = date;
                opEnd = date; need -= take;
                if (need > 0) date = cal.nextWorkday(date);
            }
            if (opStart == null) opStart = cursor;
            out.add(new OpSlot(Data.lng(op, "no"), wc, Data.lng(op, "plannedMinutesMilli"), opStart, opEnd, bookings));
            if (first == null) first = opStart;
            last = opEnd;
            cursor = opEnd;
            for (long i = 0; i < prof.queueDays(wc, queue); i++) cursor = cal.nextWorkday(cursor);
        }
        LocalDate s = first == null ? cursor : first;
        return new Plan(out, s, last, cal.workdaysBetween(s, last));
    }

    /**
     * Books the operations backward from the date the order must be finished: the last operation takes the latest free capacity on or before {@code finishBy}, each
     * earlier operation ends where the next one starts. The result's start may lie before today: then the order cannot be finished on time starting now.
     */
    Plan scheduleBackward(List<Map<String, Object>> ops, String plant, LocalDate finishBy, Map<String, Long> load) {
        PlantCalendar cal = calendar(plant);
        Map<String, Long> hours = hoursByCentre(plant);
        Map<String, Res> res = resources(plant);
        Map<String, List<Req>> reqs = requirements(res);
        CapacityProfiles prof = new CapacityProfiles(stores, config, plant);
        Map<String, Long> work = new LinkedHashMap<>(load);
        long queue = Math.max(0, config.number(PpConfigKeys.QUEUE_DAYS, null));
        LocalDate cursor = cal.previousOrSame(finishBy);
        List<OpSlot> out = new ArrayList<>();
        LocalDate lastEnd = cursor, firstStart = cursor;
        for (int i = ops.size() - 1; i >= 0; i--) {
            Map<String, Object> op = ops.get(i);
            String wc = Data.str(op, "workCentre");
            long need = Data.lng(op, "plannedMinutesMilli"), cap = capacityMilli(wc, hours);
            LocalDate date = cursor, opEnd = null, opStart = cursor;
            List<Map<String, Object>> bookings = new ArrayList<>();
            if (need <= 0) opEnd = date;
            int guard = 0;
            while (need > 0) {
                if (++guard > 3650) throw new PlatformException.Invalid("Work centre " + wc + " has no capacity in the ten years before the finish date; check its hours per day, its labour pools and tools.");
                long free = freeOn(wc, date, prof.cap(wc, date, cap), work, res, reqs);
                if (free <= 0) { date = cal.previousWorkday(date); continue; }
                long take = Math.min(free, need);
                bookings.add(0, book(wc, date, take, work, reqs));
                if (opEnd == null) opEnd = date;
                opStart = date; need -= take;
                if (need > 0) date = cal.previousWorkday(date);
            }
            if (opEnd == null) opEnd = cursor;
            out.add(0, new OpSlot(Data.lng(op, "no"), wc, Data.lng(op, "plannedMinutesMilli"), opStart, opEnd, bookings));
            if (i == ops.size() - 1) lastEnd = opEnd;
            firstStart = opStart;
            cursor = opStart;
            for (long q = 0; q < prof.queueDays(wc, queue); q++) cursor = cal.previousWorkday(cursor);
        }
        return new Plan(out, firstStart, lastEnd, cal.workdaysBetween(firstStart, lastEnd));
    }

    static long workdaysBetween(LocalDate from, LocalDate to) { return PlantCalendar.WEEKDAYS.workdaysBetween(from, to); }

    private LocalDate today() { return LocalDate.ofInstant(Instant.now(clock), java.time.ZoneOffset.UTC); }

    private List<Map<String, Object>> operationsOf(Doc o) { return Data.lines(Map.of("lines", o.data().get("operations") == null ? List.of() : o.data().get("operations"))); }

    private Doc lockSchedulable(String number) {
        Doc o = store().findForUpdate(PpDocTypes.PRODORDER, number).orElseThrow(() -> new PlatformException.NotFound("Production order " + number + " not found."));
        if (!scheduled(o)) throw new PlatformException.Conflict("Production order " + number + " is " + o.status() + " and can no longer be scheduled.");
        if (operationsOf(o).isEmpty()) throw new PlatformException.Invalid("Production order " + number + " has no operations (no released routing); there is nothing to schedule.");
        return o;
    }

    private Doc storePlan(Doc o, List<Map<String, Object>> ops, Plan plan, String mode, String actor) {
        for (int i = 0; i < ops.size(); i++) {
            OpSlot s = plan.ops().get(i);
            ops.get(i).put("schedStart", s.start().toString()); ops.get(i).put("schedEnd", s.end().toString()); ops.get(i).put("bookings", s.bookings());
        }
        Map<String, Object> m = new LinkedHashMap<>(o.data());
        m.put("operations", ops); m.put("scheduledStart", plan.start().toString()); m.put("scheduledFinish", plan.finish().toString()); m.put("leadTimeDays", plan.leadDays()); m.put("scheduleMode", mode);
        String due = Data.str(o.data(), "dueDate");
        m.put("scheduleLate", due != null && plan.finish().isAfter(LocalDate.parse(due)));
        m.put("startInPast", plan.start().isBefore(today()));
        if (!store().update(new Doc(o.id(), o.kind(), o.number(), o.companyCode(), o.status(), o.partnerId(), o.docDate(), o.currency(), o.amount(), m, o.createdBy(), o.createdAt(), actor, Instant.now(clock), o.version()))) {
            throw new PlatformException.Conflict("Production order " + o.number() + " was changed concurrently; retry.");
        }
        return store().find(PpDocTypes.PRODORDER, o.number()).orElseThrow();
    }

    /** Schedules a production order (again) forward from {@code start} (today when null) and stores the dates and bookings on it. A due date in the past of the finish flags it late. */
    @Transactional
    public Doc scheduleOrder(String number, LocalDate start, String actor) {
        Doc o = lockSchedulable(number);
        List<Map<String, Object>> ops = operationsOf(o);
        String plant = Data.str(o.data(), "plant");
        Plan plan = schedule(ops, plant, start == null ? today() : start, load(plant, number));
        return storePlan(o, ops, plan, "FORWARD", actor);
    }

    /** Schedules a production order backward from {@code finishBy} (the order's due date when null): latest start dates that still meet it; flags when the start is already in the past. */
    @Transactional
    public Doc scheduleOrderBackward(String number, LocalDate finishBy, String actor) {
        Doc o = lockSchedulable(number);
        LocalDate by = finishBy;
        if (by == null) {
            String due = Data.str(o.data(), "dueDate");
            if (due == null || due.isBlank()) throw new PlatformException.Invalid("Give the finish date, or set a due date on production order " + number + ", to schedule backward.");
            by = LocalDate.parse(due);
        }
        List<Map<String, Object>> ops = operationsOf(o);
        String plant = Data.str(o.data(), "plant");
        Plan plan = scheduleBackward(ops, plant, by, load(plant, number));
        return storePlan(o, ops, plan, "BACKWARD", actor);
    }

    /** Capable to promise: when could this quantity be made if an order started on {@code from}, given the orders already booked. */
    public Optional<LocalDate> finishDate(String material, String plant, long qtyMilli, LocalDate from) {
        Optional<PlmApi.RoutingView> rt = plm.releasedRouting(material, plant, from);
        if (rt.isEmpty() || rt.get().operations().isEmpty()) return Optional.empty();
        List<Map<String, Object>> ops = new ArrayList<>();
        for (PlmApi.Operation op : rt.get().operations()) {
            ops.add(Data.mapOf("no", op.no(), "workCentre", op.workCentre(), "plannedMinutesMilli", op.setupMinutesMilli() + java.math.BigDecimal.valueOf(op.runMinutesMilli()).multiply(java.math.BigDecimal.valueOf(qtyMilli)).divide(java.math.BigDecimal.valueOf(1000), 0, java.math.RoundingMode.HALF_UP).longValue()));
        }
        return Optional.of(schedule(ops, plant, from, load(plant, (String) null)).finish());
    }

    /** Capacity and load per work centre and working day. */
    public List<Map<String, Object>> capacity(String plant, LocalDate from, int days) {
        Map<String, Long> hours = hoursByCentre(plant), load = load(plant, (String) null);
        PlantCalendar cal = calendar(plant);
        CapacityProfiles prof = new CapacityProfiles(stores, config, plant);
        List<Map<String, Object>> out = new ArrayList<>();
        for (PlmApi.WorkCentre w : plm.workCentres(plant)) {
            long base = capacityMilli(w.code(), hours);
            List<Map<String, Object>> rows = new ArrayList<>();
            LocalDate d = cal.workday(from);
            for (int i = 0; i < days; i++) {
                long cap = prof.cap(w.code(), d, base);
                long l = load.getOrDefault(w.code() + "|" + d, 0L);
                rows.add(Data.mapOf("date", d.toString(), "capacityMilli", cap, "loadMilli", l, "utilisationBp", cap == 0 ? 0 : l * 10_000 / cap, "overloaded", l > cap));
                d = cal.nextWorkday(d);
            }
            out.add(Data.mapOf("workCentre", w.code(), "name", w.name(), "days", rows));
        }
        return out;
    }

    /** Capacity and load of the plant's labour pools and tools per working day (the resources that limit work centres). */
    public List<Map<String, Object>> resourceCapacity(String plant, LocalDate from, int days) {
        Map<String, Long> load = load(plant, (String) null);
        PlantCalendar cal = calendar(plant);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Res r : resources(plant).values()) {
            List<Map<String, Object>> rows = new ArrayList<>();
            LocalDate d = cal.workday(from);
            for (int i = 0; i < days; i++) {
                long l = load.getOrDefault("res:" + r.code() + "|" + d, 0L);
                rows.add(Data.mapOf("date", d.toString(), "capacityMilli", r.capMilli(), "loadMilli", l, "utilisationBp", r.capMilli() == 0 ? 0 : l * 10_000 / r.capMilli(), "overloaded", l > r.capMilli()));
                d = cal.nextWorkday(d);
            }
            out.add(Data.mapOf("resource", r.code(), "type", r.type(), "days", rows));
        }
        return out;
    }

    /**
     * Capacity levelling suggestions (PP-003, wave 9b). For every work centre and working day of the window whose booked load exceeds its capacity (or the free share of a labour pool or tool),
     * proposes to move the booking of the least urgent order (latest due date first) to the next working day with room, up to 10 working days beyond the window. It only reads: nothing is
     * rescheduled; a planner applies a suggestion by scheduling the order again from the proposed day (automatic application is A-907). Orders already in progress are never proposed.
     */
    public Map<String, Object> levelling(String plant, LocalDate from, int days) {
        Map<String, Long> hours = hoursByCentre(plant), work = new LinkedHashMap<>(load(plant, (String) null));
        Map<String, Res> res = resources(plant);
        Map<String, List<Req>> reqs = requirements(res);
        PlantCalendar cal = calendar(plant);
        List<LocalDate> window = new ArrayList<>();
        LocalDate d0 = cal.workday(from);
        for (int i = 0; i < days; i++) { window.add(d0); d0 = cal.nextWorkday(d0); }
        List<LocalDate> spill = new ArrayList<>(window);
        for (int i = 0; i < 10; i++) { spill.add(d0); d0 = cal.nextWorkday(d0); }
        List<Doc> movable = new ArrayList<>();
        for (Doc o : store().list(RecordStore.Query.of(PpDocTypes.PRODORDER).data("plant", plant).limit(100000))) if (("CREATED".equals(o.status()) || "RELEASED".equals(o.status()))) movable.add(o);
        List<Object> suggestions = new ArrayList<>(), unresolved = new ArrayList<>();
        for (PlmApi.WorkCentre w : plm.workCentres(plant)) {
            long cap = capacityMilli(w.code(), hours);
            for (LocalDate day : window) {
                long over = work.getOrDefault(w.code() + "|" + day, 0L) - cap;
                if (over <= 0) continue;
                List<Object[]> cands = new ArrayList<>();   // {order doc, op number, minutes on the day, due}
                for (Doc o : movable) for (Map<String, Object> op : operationsOf(o)) {
                    if (!w.code().equals(op.get("workCentre")) || !(op.get("bookings") instanceof List<?> bl)) continue;
                    for (Object x : bl) if (x instanceof Map<?, ?> bm && day.toString().equals(String.valueOf(bm.get("date")))) cands.add(new Object[] {o, Data.lng(op, "no"), Data.lng(Data.mapOf("v", bm.get("minutesMilli")), "v"), Data.str(o.data(), "dueDate")});
                }
                cands.sort((a, b) -> {
                    String da = a[3] == null ? "9999-99-99" : (String) a[3], db = b[3] == null ? "9999-99-99" : (String) b[3];
                    int c = db.compareTo(da);                                   // latest due date first: the least urgent order gives way
                    return c != 0 ? c : Long.compare((Long) b[2], (Long) a[2]);
                });
                for (Object[] c : cands) {
                    if (over <= 0) break;
                    long want = Math.min((Long) c[2], over);
                    LocalDate target = null; long free = 0;
                    for (LocalDate t : spill) {
                        if (!t.isAfter(day)) continue;
                        long f = freeOn(w.code(), t, cap, work, res, reqs);
                        if (f > 0) { target = t; free = f; break; }
                    }
                    if (target == null) break;
                    long move = Math.min(want, free);
                    work.merge(w.code() + "|" + day, -move, Long::sum);
                    for (Req r : reqs.getOrDefault(w.code(), List.of())) work.merge("res:" + r.resource() + "|" + day, -((move * r.ratioPct() + 99) / 100), Long::sum);
                    book(w.code(), target, move, work, reqs);
                    over -= move;
                    Doc o = (Doc) c[0];
                    String due = (String) c[3];
                    Map<String, Object> sg = Data.mapOf("workCentre", w.code(), "order", o.number(), "operation", c[1], "fromDate", day.toString(), "toDate", target.toString(), "minutesMilli", move, "dueDate", due,
                            "lateRisk", due != null && target.isAfter(LocalDate.parse(due)));
                    sg.put("action", "Schedule " + o.number() + " again from " + target + " (operation " + c[1] + " moves from " + day + ").");
                    suggestions.add(sg);
                }
                if (over > 0) unresolved.add(Data.mapOf("workCentre", w.code(), "date", day.toString(), "overMilli", over));
            }
        }
        return Data.mapOf("plant", plant, "from", window.isEmpty() ? null : window.get(0).toString(), "days", days, "suggestions", suggestions, "unresolved", unresolved,
                "note", "Suggestions only: nothing was moved. Apply one by scheduling the order again from the proposed day; operations after the moved one follow the order's own sequence.");
    }

    public static final List<String> RULES = List.of("FIFO", "EDD", "SPT", "CRITICAL_RATIO");

    /** Total planned milli-minutes of the order's operations. */
    private static long minutesOf(List<Map<String, Object>> ops) { long t = 0; for (Map<String, Object> op : ops) t += Data.lng(op, "plannedMinutesMilli"); return t; }

    private List<Doc> candidates(String plant) {
        List<Doc> out = new ArrayList<>();
        for (Doc o : store().list(RecordStore.Query.of(PpDocTypes.PRODORDER).data("plant", plant).limit(100000)))
            if (("CREATED".equals(o.status()) || "RELEASED".equals(o.status())) && !operationsOf(o).isEmpty() && !"REWORK".equals(Data.str(o.data(), "orderType"))) out.add(o);
        out.sort(Comparator.comparing(Doc::number));
        return out;
    }

    private static final LocalDate FAR = LocalDate.of(9999, 12, 31);

    private List<Doc> ordered(List<Doc> orders, String rule, LocalDate from, PlantCalendar cal, long dayMilli) {
        List<Doc> l = new ArrayList<>(orders);
        Comparator<Doc> byNo = Comparator.comparing(Doc::number);
        LocalDate fromWd = cal.workday(from);
        switch (rule) {
            case "FIFO" -> l.sort(byNo);
            case "EDD" -> l.sort(Comparator.<Doc, LocalDate>comparing(o -> Data.str(o.data(), "dueDate") == null ? FAR : LocalDate.parse(Data.str(o.data(), "dueDate"))).thenComparing(byNo));
            case "SPT" -> l.sort(Comparator.<Doc>comparingLong(o -> minutesOf(operationsOf(o))).thenComparing(byNo));
            case "CRITICAL_RATIO" -> l.sort(Comparator.<Doc>comparingDouble(o -> {
                String due = Data.str(o.data(), "dueDate");
                if (due == null) return Double.MAX_VALUE;
                LocalDate dd = LocalDate.parse(due);
                if (dd.isBefore(fromWd)) return -1.0;
                return (double) cal.workdaysBetween(fromWd, dd) / Math.max(1.0, (double) minutesOf(operationsOf(o)) / dayMilli);
            }).thenComparing(byNo));
            default -> throw new PlatformException.Invalid("Unknown sequencing rule " + rule + "; use one of " + RULES + ".");
        }
        return l;
    }

    /**
     * Sequences the not yet started orders of a plant by a dispatching rule (FIFO by order number, EDD earliest due date, SPT shortest processing time, CRITICAL_RATIO
     * time left over time needed), schedules them one after the other against the capacity that orders in progress leave, and reports lateness. Nothing is stored.
     */
    public Map<String, Object> sequence(String plant, String rule, LocalDate from) {
        PlantCalendar cal = calendar(plant);
        List<Doc> cands = candidates(plant);
        Set<String> nums = new java.util.HashSet<>(); for (Doc c : cands) nums.add(c.number());
        Map<String, Long> work = load(plant, nums);
        long dayMilli = 8 * 60_000L;
        LocalDate start = from == null ? today() : from;
        List<Map<String, Object>> rows = new ArrayList<>();
        long tardy = 0, late = 0; LocalDate end = null;
        for (Doc o : ordered(cands, rule, start, cal, dayMilli)) {
            Plan p = schedule(operationsOf(o), plant, start, work);
            addBookings(work, p);
            String due = Data.str(o.data(), "dueDate");
            long days = due == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(LocalDate.parse(due), p.finish()));
            tardy += days; if (days > 0) late++;
            if (end == null || p.finish().isAfter(end)) end = p.finish();
            rows.add(Data.mapOf("order", o.number(), "material", Data.str(o.data(), "material"), "dueDate", due, "start", p.start().toString(), "finish", p.finish().toString(), "tardinessDays", days, "minutesMilli", minutesOf(operationsOf(o))));
        }
        return Data.mapOf("plant", plant, "rule", rule, "from", start.toString(), "orders", rows, "totalTardinessDays", tardy, "lateOrders", late, "makespanEnd", end == null ? null : end.toString());
    }

    /** Runs every rule and names the best by total tardiness, then late orders, then the day the last order finishes (ties keep the order of RULES). */
    public Map<String, Object> compareRules(String plant, LocalDate from) {
        List<Map<String, Object>> results = new ArrayList<>();
        Map<String, Object> best = null;
        for (String r : RULES) {
            Map<String, Object> s = sequence(plant, r, from);
            results.add(Data.mapOf("rule", r, "totalTardinessDays", s.get("totalTardinessDays"), "lateOrders", s.get("lateOrders"), "makespanEnd", s.get("makespanEnd")));
            if (best == null || better(s, best)) best = s;
        }
        return Data.mapOf("plant", plant, "results", results, "best", best == null ? null : best.get("rule"));
    }

    private static boolean better(Map<String, Object> a, Map<String, Object> b) {
        int c = Long.compare(Data.lng(a, "totalTardinessDays"), Data.lng(b, "totalTardinessDays"));
        if (c == 0) c = Long.compare(Data.lng(a, "lateOrders"), Data.lng(b, "lateOrders"));
        if (c == 0) { String x = Data.str(a, "makespanEnd"), y = Data.str(b, "makespanEnd"); c = x == null || y == null ? 0 : x.compareTo(y); }
        return c < 0;
    }

    /** Stores the sequence of a rule: every not yet started order of the plant is scheduled in that order, so the bookings of the sequence replace the earlier ones. */
    @Transactional
    public Map<String, Object> applySequence(String plant, String rule, LocalDate from, String actor) {
        PlantCalendar cal = calendar(plant);
        List<Doc> cands = candidates(plant);
        Set<String> nums = new java.util.HashSet<>(); for (Doc c : cands) nums.add(c.number());
        Map<String, Long> work = load(plant, nums);
        LocalDate start = from == null ? today() : from;
        List<Map<String, Object>> rows = new ArrayList<>();
        int seq = 0;
        for (Doc c : ordered(cands, rule, start, cal, 8 * 60_000L)) {
            Doc o = lockSchedulable(c.number());
            List<Map<String, Object>> ops = operationsOf(o);
            Plan p = schedule(ops, plant, start, work);
            addBookings(work, p);
            Doc stored = storePlan(o, ops, p, "SEQUENCE_" + rule, actor);
            Map<String, Object> m = new LinkedHashMap<>(stored.data()); m.put("sequenceNo", ++seq); m.put("sequenceRule", rule);
            store().update(new Doc(stored.id(), stored.kind(), stored.number(), stored.companyCode(), stored.status(), stored.partnerId(), stored.docDate(), stored.currency(), stored.amount(), m, stored.createdBy(), stored.createdAt(), actor, Instant.now(clock), stored.version()));
            rows.add(Data.mapOf("order", o.number(), "sequenceNo", seq, "start", p.start().toString(), "finish", p.finish().toString()));
        }
        return Data.mapOf("plant", plant, "rule", rule, "orders", rows);
    }
}
