package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler.Act;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler.Cal;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler.Link;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Activity networks (PS-001), critical path and schedule risk (PS-009). A network belongs to a project; its activities carry duration in working days, dependencies (FS, SS, FF, SF with lags, entered as
 * text such as "A10 FS+2, A20 SS"), optional resource and constraints. The schedule is computed on request from the stored lines, never stored, so it cannot go stale.
 */
@Service
public class NetworkService {
    public record PredRef(String id, String type, int lag) {}

    private static final Pattern PRED_REST = Pattern.compile("^(?:(FS|SS|FF|SF))?\\s*(?:([+-])\\s*(\\d+)\\s*d?)?$", Pattern.CASE_INSENSITIVE);

    private final RecordStores stores;
    private final ConfigApi config;

    public NetworkService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("ps"); }

    /** Parses "A10 FS+2, A20 SS, A30" (comma or semicolon separated). A malformed entry is added to {@code errors} when it is not null, otherwise it throws. */
    public static List<PredRef> parsePreds(String text, List<String> errors) {
        List<PredRef> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        for (String raw : text.split("[,;]")) {
            String s = raw.trim();
            if (s.isEmpty()) continue;
            String[] t = s.split("\\s+", 2);
            Matcher m = PRED_REST.matcher(t.length > 1 ? t[1].trim() : "");
            if (!m.matches() || (t.length > 1 && t[1].trim().isEmpty())) {
                String msg = "Predecessor \"" + s + "\" is not of the form ID TYPE LAG (for example A10 FS+2).";
                if (errors == null) throw new PlatformException.Invalid(msg);
                errors.add(msg); continue;
            }
            String type = m.group(1) != null ? m.group(1).toUpperCase(java.util.Locale.ROOT) : "FS";
            int lag = m.group(3) == null ? 0 : Integer.parseInt(m.group(3)) * ("-".equals(m.group(2)) ? -1 : 1);
            out.add(new PredRef(t[0], type, lag));
        }
        return out;
    }

    private static LocalDate date(String s, String what, List<String> errors) {
        if (s == null) return null;
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { errors.add(what + " " + s + " is not a date (YYYY-MM-DD)."); return null; }
    }

    // ---- validation ---------------------------------------------------------------------------------------------------------------------------

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElse(null);
        if (prj == null) throw new PlatformException.Invalid("Project " + Data.str(d.data(), "project") + " not found.");
        if ("CANCELLED".equals(prj.status()) || "CLOSED".equals(prj.status())) errors.add("Project " + prj.number() + " is " + prj.status() + "; its network cannot be changed.");
        if (!prj.companyCode().equals(d.companyCode())) errors.add("The company code must be the project's (" + prj.companyCode() + ").");
        date(Data.str(d.data(), "startDate"), "Start", errors); date(Data.str(d.data(), "targetDate"), "Target finish", errors);
        String cal = Data.str(d.data(), "calendar");
        if (cal != null && store().find("ref." + PsDocTypes.CALENDAR, cal).filter(c -> !"INACTIVE".equals(c.status())).isEmpty()) errors.add("Calendar " + cal + " is not configured.");
        Map<String, Integer> pos = new LinkedHashMap<>();
        Set<String> leaves = new HashSet<>();
        for (Map<String, Object> w : Data.lines(prj.data())) if (Data.bool(w, "leaf")) leaves.add(Data.str(w, "wbs"));
        List<Map<String, Object>> lines = Data.lines(d.data());
        int row = 0;
        for (Map<String, Object> l : lines) {
            row++;
            String id = Data.str(l, "id");
            if (id == null || !id.matches("[A-Za-z0-9_.\\-]+")) { errors.add("Line " + row + ": the activity ID may use letters, digits, dot, dash and underscore only."); continue; }
            if (pos.put(id, row) != null) errors.add("Activity " + id + " appears twice.");
            long dur = l.get("duration") == null ? -1 : Data.lng(l, "duration");
            if (dur < 0 || dur > 36500) errors.add("Activity " + id + ": duration must be 0 to 36500 working days.");
            long o = l.get("optimistic") == null ? dur : Data.lng(l, "optimistic"), p = l.get("pessimistic") == null ? dur : Data.lng(l, "pessimistic");
            if (o < 0 || o > dur || p < dur) errors.add("Activity " + id + ": optimistic must be 0 to the duration and pessimistic at least the duration.");
            String w = Data.str(l, "wbs");
            if (w != null && !leaves.contains(w)) errors.add("Activity " + id + ": WBS element " + w + " is not a leaf of project " + prj.number() + ".");
            String res = Data.str(l, "resource");
            if (res != null) {
                Doc r = store().find("ref." + PsDocTypes.RESOURCE, res).filter(x -> !"INACTIVE".equals(x.status())).orElse(null);
                if (r == null) errors.add("Activity " + id + ": resource " + res + " is not configured.");
                else {
                    long u = l.get("units") == null ? 0 : Data.lng(l, "units");
                    if (u <= 0) errors.add("Activity " + id + ": a resource needs units per day above zero.");
                    else if (u > Data.lng(r.data(), "capacityPerDay")) errors.add("Activity " + id + ": needs " + u + " units of " + res + " per day but only " + Data.lng(r.data(), "capacityPerDay") + " exist, so it can never be scheduled.");
                }
            } else if (l.get("units") != null && Data.lng(l, "units") != 0) errors.add("Activity " + id + ": units without a resource.");
            date(Data.str(l, "notBefore"), "Activity " + id + ": start-no-earlier-than", errors); date(Data.str(l, "levelledStart"), "Activity " + id + ": levelled start", errors); date(Data.str(l, "deadline"), "Activity " + id + ": finish-no-later-than", errors);
        }
        for (Map<String, Object> l : lines) {
            String id = Data.str(l, "id");
            for (PredRef p : parsePreds(Data.str(l, "preds"), errors)) {
                if (p.id().equals(id)) errors.add("Activity " + id + " cannot precede itself.");
                else if (!pos.containsKey(p.id())) errors.add("Activity " + id + ": predecessor " + p.id() + " is not in this network.");
                if (Math.abs(p.lag()) > 3650) errors.add("Activity " + id + ": lag of " + p.lag() + " days is out of range.");
            }
        }
        if (lines.isEmpty()) errors.add("A network needs at least one activity.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        try { NetworkScheduler.schedule(acts(lines, Cal.standard(LocalDate.now()), true), null, null); }
        catch (NetworkScheduler.Cyclic c) { throw new PlatformException.Invalid(c.getMessage()); }
        return d;
    }

    // ---- model ---------------------------------------------------------------------------------------------------------------------------------

    public static final class Model {
        public Doc doc, project;
        public Cal cal;
        public LocalDate start;
        public List<Map<String, Object>> lines;
        public List<Act> acts;
        public Integer target;
        public String calendarName;
    }

    static List<Act> acts(List<Map<String, Object>> lines, Cal cal, boolean validateOnly) { return acts(lines, cal, validateOnly, true); }

    static List<Act> acts(List<Map<String, Object>> lines, Cal cal, boolean validateOnly, boolean useLevelled) {
        List<Act> out = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            int dur = (int) Data.lng(l, "duration");
            int o = l.get("optimistic") == null ? dur : (int) Data.lng(l, "optimistic"), p = l.get("pessimistic") == null ? dur : (int) Data.lng(l, "pessimistic");
            List<Link> links = new ArrayList<>();
            for (PredRef r : parsePreds(Data.str(l, "preds"), null)) links.add(new Link(r.id(), r.type(), r.lag()));
            Integer nb = null, cap = null;
            if (!validateOnly) {
                if (Data.str(l, "notBefore") != null) nb = cal.countBefore(LocalDate.parse(Data.str(l, "notBefore")));
                if (useLevelled && Data.str(l, "levelledStart") != null) nb = Math.max(nb == null ? 0 : nb, cal.countBefore(LocalDate.parse(Data.str(l, "levelledStart"))));
                if (Data.str(l, "deadline") != null) cap = cal.countBefore(LocalDate.parse(Data.str(l, "deadline")).plusDays(1));
            }
            out.add(new Act(Data.str(l, "id"), dur, o, p, nb, cap, links));
        }
        return out;
    }

    private Cal calendar(String code, LocalDate start) {
        if (code == null) return Cal.standard(start);
        Doc c = store().find("ref." + PsDocTypes.CALENDAR, code).orElseThrow(() -> new PlatformException.Invalid("Calendar " + code + " is not configured."));
        Set<DayOfWeek> work = EnumSet.noneOf(DayOfWeek.class);
        String wd = Data.str(c.data(), "workdays");
        if (wd != null) for (String x : wd.split("[,\\s]+")) {
            if (x.isBlank()) continue;
            DayOfWeek day = switch (x.toUpperCase(java.util.Locale.ROOT).substring(0, Math.min(3, x.length()))) { case "MON" -> DayOfWeek.MONDAY; case "TUE" -> DayOfWeek.TUESDAY; case "WED" -> DayOfWeek.WEDNESDAY; case "THU" -> DayOfWeek.THURSDAY; case "FRI" -> DayOfWeek.FRIDAY; case "SAT" -> DayOfWeek.SATURDAY; case "SUN" -> DayOfWeek.SUNDAY; default -> throw new PlatformException.Invalid("Calendar " + code + ": " + x + " is not a day (MON..SUN)."); };
            work.add(day);
        }
        Set<LocalDate> hol = new HashSet<>();
        String hs = Data.str(c.data(), "holidays");
        if (hs != null) for (String x : hs.split("[,;\\s]+")) if (!x.isBlank()) { try { hol.add(LocalDate.parse(x)); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Calendar " + code + ": holiday " + x + " is not a date (YYYY-MM-DD)."); } }
        return new Cal(start, work, hol);
    }

    public Model load(String number) {
        Doc n = store().find(PsDocTypes.NETWORK, number).orElseThrow(() -> new PlatformException.NotFound("Network " + number + " does not exist."));
        return load(n);
    }

    public Model load(Doc n) { return load(n, true); }

    public Model load(Doc n, boolean useLevelled) {
        Model m = new Model();
        m.doc = n;
        m.project = store().find(PsDocTypes.PROJECT, Data.str(n.data(), "project")).orElseThrow(() -> new PlatformException.NotFound("Project not found."));
        m.start = LocalDate.parse(Data.str(n.data(), "startDate") != null ? Data.str(n.data(), "startDate") : Data.str(m.project.data(), "startDate"));
        m.calendarName = Data.str(n.data(), "calendar");
        m.cal = calendar(m.calendarName, m.start);
        m.lines = Data.lines(n.data());
        m.acts = acts(m.lines, m.cal, false, useLevelled);
        m.target = Data.str(n.data(), "targetDate") == null ? null : m.cal.countBefore(LocalDate.parse(Data.str(n.data(), "targetDate")).plusDays(1));
        return m;
    }

    /** Lines of every active network (optionally of given projects) the caller can read: the caller passes what its document engine returned. */
    public List<Model> loadAll(List<Doc> networks) {
        List<Model> out = new ArrayList<>();
        for (Doc n : networks) if ("ACTIVE".equals(n.status())) out.add(load(n));
        return out;
    }

    // ---- schedule ---------------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> schedule(String number) {
        Model m = load(number);
        NetworkScheduler.Schedule s;
        try { s = NetworkScheduler.schedule(m.acts, null, m.target); } catch (NetworkScheduler.Cyclic c) { throw new PlatformException.Invalid(c.getMessage()); }
        return report(m, s);
    }

    Map<String, Object> report(Model m, NetworkScheduler.Schedule s) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int critical = 0;
        boolean negative = false;
        for (int i = 0; i < s.acts.size(); i++) {
            Map<String, Object> l = m.lines.get(i);
            boolean crit = s.critical(i);
            if (crit) critical++;
            if (s.tf[i] < 0) negative = true;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", s.acts.get(i).id()); r.put("name", Data.str(l, "name")); r.put("wbs", Data.str(l, "wbs")); r.put("duration", (long) s.acts.get(i).duration()); r.put("preds", Data.str(l, "preds")); r.put("resource", Data.str(l, "resource")); r.put("units", l.get("units") == null ? 0L : Data.lng(l, "units"));
            r.put("earlyStart", m.cal.startDate(s.es[i], s.ef[i]).toString()); r.put("earlyFinish", m.cal.finishDate(s.es[i], s.ef[i]).toString()); r.put("lateStart", m.cal.startDate(Math.max(0, s.ls[i]), Math.max(0, s.lf[i])).toString()); r.put("lateFinish", m.cal.finishDate(Math.max(0, s.ls[i]), Math.max(0, s.lf[i])).toString());
            r.put("startIndex", (long) s.es[i]); r.put("totalFloat", (long) s.tf[i]); r.put("freeFloat", (long) s.ff[i]); r.put("critical", crit);
            rows.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("network", m.doc.number()); out.put("project", Data.str(m.doc.data(), "project")); out.put("calendar", m.calendarName == null ? "Monday to Friday, no holidays" : m.calendarName); out.put("start", m.cal.first().toString());
        out.put("finish", s.finish == 0 ? m.cal.first().toString() : m.cal.dateAt(s.finish - 1).toString()); out.put("durationDays", (long) s.finish);
        out.put("targetDate", Data.str(m.doc.data(), "targetDate")); out.put("negativeFloat", negative); out.put("criticalActivities", (long) critical);
        out.put("criticalPath", NetworkScheduler.criticalChain(s)); out.put("rows", rows);
        out.put("assumption", "Durations are working days of the calendar; an activity occupies its working days from its start (a milestone has no duration). Lags are working days. Float is measured against the project finish or the target date when one is set; critical means total float of zero or less.");
        return out;
    }

    // ---- schedule risk --------------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> risk(String number, Integer iterations, Long seed, String targetDate) {
        Model m = load(number);
        long max = config.number(PsModuleConfig.Keys.RISK_MAX, null);
        int it = iterations == null ? (int) config.number(PsModuleConfig.Keys.RISK_ITERATIONS, null) : iterations;
        if (it < 10 || it > max) throw new PlatformException.Invalid("Iterations must be between 10 and " + max + ".");
        long sd = seed == null ? config.number(PsModuleConfig.Keys.RISK_SEED, null) : seed;
        LocalDate target;
        try { target = targetDate != null && !targetDate.isBlank() ? LocalDate.parse(targetDate) : Data.str(m.doc.data(), "targetDate") != null ? LocalDate.parse(Data.str(m.doc.data(), "targetDate")) : null; }
        catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
        NetworkScheduler.Simulation sim;
        try { sim = NetworkScheduler.simulate(m.acts, it, sd); } catch (NetworkScheduler.Cyclic c) { throw new PlatformException.Invalid(c.getMessage()); }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("network", m.doc.number()); out.put("iterations", (long) it); out.put("seed", sd); out.put("distribution", "triangular (optimistic, planned, pessimistic durations; whole working days)");
        out.put("deterministicFinish", finishDate(m, sim.deterministicFinish()));
        List<Map<String, Object>> pcts = new ArrayList<>();
        for (int p : new int[] {10, 50, 80, 90, 95}) pcts.add(Data.mapOf("percentile", (long) p, "finish", finishDate(m, sim.percentile(p)), "workingDays", (long) sim.percentile(p)));
        out.put("percentiles", pcts);
        if (target != null) {
            int idx = m.cal.countBefore(target.plusDays(1));
            out.put("targetDate", target.toString()); out.put("confidenceBp", Math.round(sim.confidence(idx) * 10000));
        }
        TreeMap<Integer, Integer> hist = new TreeMap<>();
        for (int f : sim.finishes()) hist.merge(f, 1, Integer::sum);
        List<Map<String, Object>> h = new ArrayList<>();
        int cum = 0;
        for (var e : hist.entrySet()) { cum += e.getValue(); h.add(Data.mapOf("finish", finishDate(m, e.getKey()), "runs", (long) e.getValue(), "cumulativeBp", Math.round(cum * 10000.0 / it))); }
        out.put("histogram", h);
        List<Map<String, Object>> crit = new ArrayList<>();
        for (int i = 0; i < m.acts.size(); i++) crit.add(Data.mapOf("id", m.acts.get(i).id(), "name", Data.str(m.lines.get(i), "name"), "criticalityBp", Math.round(sim.criticalityShare()[i] * 10000)));
        crit.sort((a, b) -> Long.compare((Long) b.get("criticalityBp"), (Long) a.get("criticalityBp")));
        out.put("criticality", crit);
        out.put("assumption", "Each run draws every activity's duration from a triangular distribution (optimistic, planned, pessimistic) with a seeded generator, so the same seed gives the same answer; activities are independent; the planned network logic does not change between runs. Criticality is the share of runs in which the activity has zero or negative float.");
        return out;
    }

    private static String finishDate(Model m, int exclusiveEnd) { return exclusiveEnd == 0 ? m.cal.first().toString() : m.cal.dateAt(exclusiveEnd - 1).toString(); }

    // ---- exchange ----------------------------------------------------------------------------------------------------------------------------------------

    public int hoursPerDay() { return (int) config.number(PsModuleConfig.Keys.HOURS_PER_DAY, null); }

    /**
     * Parses a schedule file into a header and lines ready for creating a network; WBS links that are not leaves of the project are dropped with a warning. A calendar or resource of
     * the file is matched to configuration by code: a match is used, a calendar or resource that is not configured is NOT created (configuration is the administrator's), the
     * link is dropped with a warning and the values are returned as proposals to configure.
     */
    public Map<String, Object> importFile(Doc project, String format, String content) {
        ScheduleExchange.Imported imp = ScheduleExchange.parse(format, content, hoursPerDay());
        Set<String> leaves = new HashSet<>();
        for (Map<String, Object> w : Data.lines(project.data())) if (Data.bool(w, "leaf")) leaves.add(Data.str(w, "wbs"));
        List<String> warnings = new ArrayList<>(imp.warnings());
        for (Map<String, Object> l : imp.lines()) if (Data.str(l, "wbs") != null && !leaves.contains(Data.str(l, "wbs"))) { warnings.add("Activity " + Data.str(l, "id") + ": WBS element " + Data.str(l, "wbs") + " is not a leaf of the project; link dropped."); l.remove("wbs"); }
        Map<String, Object> header = Data.mapOf("project", project.number(), "name", imp.name() == null || imp.name().isBlank() ? "Imported " + format : imp.name(), "companyCode", project.companyCode());
        Map<String, Object> proposals = new java.util.LinkedHashMap<>();
        ScheduleExchange.CalendarData cal = imp.extras().calendar();
        if (cal != null) {
            String code = ScheduleExchange.code(cal.name(), null);
            if (store().find("ref." + PsDocTypes.CALENDAR, code).isPresent()) header.put("calendar", code);
            else {
                warnings.add("Calendar " + cal.name() + " is not configured; the network uses the standard calendar. Create the working calendar " + code + " in Configuration (days " + cal.workdays() + ", " + cal.holidays().size() + " holiday(s)).");
                proposals.put("calendar", Data.mapOf("code", code, "name", cal.name(), "workdays", cal.workdays(), "holidays", String.join(", ", cal.holidays())));
            }
        }
        List<Object> resProposals = new ArrayList<>();
        Set<String> missing = new HashSet<>();
        for (ScheduleExchange.ResourceData r : imp.extras().resources()) {
            if (store().find("ref." + PsDocTypes.RESOURCE, r.code()).isPresent()) continue;
            missing.add(r.code());
            resProposals.add(Data.mapOf("code", r.code(), "name", r.name(), "capacityPerDay", r.capacityPerDay()));
        }
        for (Map<String, Object> l : imp.lines()) if (Data.str(l, "resource") != null && missing.contains(Data.str(l, "resource"))) { warnings.add("Activity " + Data.str(l, "id") + ": resource " + Data.str(l, "resource") + " is not configured; the assignment is dropped."); l.remove("resource"); l.remove("units"); }
        if (!resProposals.isEmpty()) proposals.put("resources", resProposals);
        return Data.mapOf("header", header, "lines", imp.lines(), "warnings", warnings, "proposals", proposals);
    }

    public Map<String, Object> exportFile(String number, String format) {
        Model m = load(number);
        ScheduleExchange.CalendarData cal = null;
        if (m.calendarName != null) {
            Doc c = store().find("ref." + PsDocTypes.CALENDAR, m.calendarName).orElse(null);
            if (c != null) {
                List<String> hol = new ArrayList<>();
                if (Data.str(c.data(), "holidays") != null) for (String h : Data.str(c.data(), "holidays").split("[,;\\s]+")) if (!h.isBlank()) hol.add(h);
                cal = new ScheduleExchange.CalendarData(Data.str(c.data(), "name") == null ? m.calendarName : Data.str(c.data(), "name"), Data.str(c.data(), "workdays"), hol);
            }
        }
        List<ScheduleExchange.ResourceData> res = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> l : m.lines) if (Data.str(l, "resource") != null && seen.add(Data.str(l, "resource"))) {
            Doc r = store().find("ref." + PsDocTypes.RESOURCE, Data.str(l, "resource")).orElse(null);
            res.add(new ScheduleExchange.ResourceData(Data.str(l, "resource"), r == null || Data.str(r.data(), "name") == null ? Data.str(l, "resource") : Data.str(r.data(), "name"), r == null || r.data().get("capacityPerDay") == null ? null : Data.lng(r.data(), "capacityPerDay")));
        }
        String content = ScheduleExchange.export(format, Data.str(m.doc.data(), "name"), m.lines, hoursPerDay(), new ScheduleExchange.Extras(cal, res));
        String ext = switch (format) { case "MSPXML" -> "xml"; case "P6XER" -> "xer"; default -> "xml"; };
        return Data.mapOf("format", format, "filename", number + "." + ext, "content", content);
    }
}
