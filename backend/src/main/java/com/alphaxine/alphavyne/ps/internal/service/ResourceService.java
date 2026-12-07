package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler.Schedule;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Resource loading and levelling across projects and sites (PS-008). Loading adds up, per resource and working day, the units that the activities of every active network the caller may read need
 * when scheduled as planned (a start set by an earlier levelling run counts), against the units the resource has. Levelling is a serial schedule generation: activities are taken in order of late
 * start (then early start), placed at the earliest day their dependencies allow and the resource has units free for the whole duration. It never splits an activity and may move the finish later;
 * the result is a proposal until it is applied, which writes each moved activity's levelled start onto its network.
 */
@Service
public class ResourceService {
    private final RecordStores stores;
    private final NetworkService networks;

    public ResourceService(RecordStores stores, NetworkService networks) { this.stores = stores; this.networks = networks; }

    private RecordStore store() { return stores.of("ps"); }

    private Map<String, Long> capacities() {
        Map<String, Long> cap = new HashMap<>();
        for (Doc r : store().list(RecordStore.Query.of("ref." + PsDocTypes.RESOURCE).status("ACTIVE").limit(5000))) cap.put(r.number(), Data.lng(r.data(), "capacityPerDay"));
        return cap;
    }

    private static String siteOf(NetworkService.Model m, Map<String, Object> line) {
        String s = Data.str(line, "site");
        if (s == null) s = Data.str(m.project.data(), "site");
        return s == null ? "(no site)" : s;
    }

    private record Use(String resource, LocalDate day, long units, String site, String network, String project, String activity) {}

    private List<Use> uses(NetworkService.Model m, Schedule s, int[] es) {
        List<Use> out = new ArrayList<>();
        for (int i = 0; i < m.acts.size(); i++) {
            Map<String, Object> l = m.lines.get(i);
            String res = Data.str(l, "resource");
            if (res == null || m.acts.get(i).duration() == 0) continue;
            long units = Data.lng(l, "units");
            for (int k = es[i]; k < es[i] + m.acts.get(i).duration(); k++) out.add(new Use(res, m.cal.dateAt(k), units, siteOf(m, l), m.doc.number(), Data.str(m.doc.data(), "project"), m.acts.get(i).id()));
        }
        return out;
    }

    private static Schedule sched(NetworkService.Model m) {
        try { return NetworkScheduler.schedule(m.acts, null, m.target); } catch (NetworkScheduler.Cyclic c) { throw new PlatformException.Invalid(c.getMessage()); }
    }

    /** @param models the active networks the caller may read; @param resource optional filter. */
    public Map<String, Object> loading(List<NetworkService.Model> models, String resource, LocalDate from, LocalDate to) {
        List<Use> all = new ArrayList<>();
        for (NetworkService.Model m : models) { Schedule s = sched(m); all.addAll(uses(m, s, s.es)); }
        return summarise(all, resource, from, to, "scheduled as planned");
    }

    private Map<String, Object> summarise(List<Use> all, String resource, LocalDate from, LocalDate to, String basis) {
        Map<String, Long> cap = capacities();
        Map<String, TreeMap<LocalDate, Long>> byRes = new TreeMap<>();
        Map<String, Map<LocalDate, Map<String, Long>>> bySite = new HashMap<>();
        Map<String, Map<LocalDate, List<String>>> who = new HashMap<>();
        for (Use u : all) {
            if (resource != null && !resource.isBlank() && !resource.equals(u.resource())) continue;
            if ((from != null && u.day().isBefore(from)) || (to != null && u.day().isAfter(to))) continue;
            byRes.computeIfAbsent(u.resource(), k -> new TreeMap<>()).merge(u.day(), u.units(), Long::sum);
            bySite.computeIfAbsent(u.resource(), k -> new HashMap<>()).computeIfAbsent(u.day(), k -> new TreeMap<>()).merge(u.site(), u.units(), Long::sum);
            who.computeIfAbsent(u.resource(), k -> new HashMap<>()).computeIfAbsent(u.day(), k -> new ArrayList<>()).add(u.network() + ":" + u.activity());
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var e : byRes.entrySet()) {
            long c = cap.getOrDefault(e.getKey(), 0L), peak = 0, over = 0, unitDays = 0;
            List<Map<String, Object>> daily = new ArrayList<>();
            TreeMap<LocalDate, long[]> weeks = new TreeMap<>();
            for (var d : e.getValue().entrySet()) {
                long u = d.getValue();
                peak = Math.max(peak, u); unitDays += u; if (u > c) over++;
                daily.add(Data.mapOf("date", d.getKey().toString(), "units", u, "capacity", c, "overload", Math.max(0, u - c), "bySite", bySite.get(e.getKey()).get(d.getKey()), "activities", who.get(e.getKey()).get(d.getKey())));
                long[] w = weeks.computeIfAbsent(d.getKey().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), k -> new long[3]);
                w[0] = Math.max(w[0], u); w[1] += u; if (u > c) w[2]++;
            }
            List<Map<String, Object>> weekly = new ArrayList<>();
            for (var w : weeks.entrySet()) weekly.add(Data.mapOf("weekStart", w.getKey().toString(), "peakUnits", w.getValue()[0], "unitDays", w.getValue()[1], "overloadedDays", w.getValue()[2]));
            Map<String, Long> siteTotals = new TreeMap<>();
            for (var d : bySite.get(e.getKey()).values()) for (var s : d.entrySet()) siteTotals.merge(s.getKey(), s.getValue(), Long::sum);
            rows.add(Data.mapOf("resource", e.getKey(), "capacityPerDay", c, "peakUnits", peak, "overloadedDays", over, "unitDays", unitDays, "unitDaysBySite", siteTotals, "weekly", weekly, "daily", daily));
        }
        return Data.mapOf("basis", basis, "resources", rows, "unconfigured", rows.stream().filter(r -> (Long) r.get("capacityPerDay") == 0).map(r -> r.get("resource")).toList());
    }

    // ---- levelling ------------------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> level(List<NetworkService.Model> models, String resource) {
        Map<String, Long> cap = capacities();
        int total = 0;
        List<Schedule> early = new ArrayList<>();
        List<Use> before = new ArrayList<>();
        for (NetworkService.Model m : models) { Schedule s = sched(m); early.add(s); before.addAll(uses(m, s, s.es)); total += m.acts.size(); }
        int[][] es = new int[models.size()][], ef = new int[models.size()][];
        boolean[][] done = new boolean[models.size()][];
        Map<String, Map<LocalDate, Long>> used = new HashMap<>();
        for (int k = 0; k < models.size(); k++) { int n = models.get(k).acts.size(); es[k] = new int[n]; ef[k] = new int[n]; done[k] = new boolean[n]; }
        List<Map<String, Integer>> byId = new ArrayList<>();
        for (NetworkService.Model m : models) byId.add(NetworkScheduler.index(m.acts));
        for (int placed = 0; placed < total; placed++) {
            int bk = -1, bi = -1;
            LocalDate bLs = null, bEs = null;
            for (int k = 0; k < models.size(); k++) for (int i = 0; i < models.get(k).acts.size(); i++) {
                if (done[k][i]) continue;
                boolean ready = true;
                for (NetworkScheduler.Link l : models.get(k).acts.get(i).preds()) if (!done[k][byId.get(k).get(l.pred())]) { ready = false; break; }
                if (!ready) continue;
                LocalDate ls = models.get(k).cal.startDate(Math.max(0, early.get(k).ls[i]), Math.max(0, early.get(k).lf[i])), e0 = models.get(k).cal.startDate(early.get(k).es[i], early.get(k).ef[i]);
                boolean better = bk < 0 || ls.isBefore(bLs) || (ls.equals(bLs) && (e0.isBefore(bEs) || (e0.equals(bEs) && (models.get(k).doc.number() + models.get(k).acts.get(i).id()).compareTo(models.get(bk).doc.number() + models.get(bk).acts.get(bi).id()) < 0)));
                if (better) { bk = k; bi = i; bLs = ls; bEs = e0; }
            }
            NetworkService.Model m = models.get(bk);
            NetworkScheduler.Act a = m.acts.get(bi);
            int s = a.notBefore() == null ? 0 : Math.max(0, a.notBefore());
            for (NetworkScheduler.Link l : a.preds()) { int p = byId.get(bk).get(l.pred()); s = Math.max(s, NetworkScheduler.forward(l, a.duration(), es[bk][p], ef[bk][p])); }
            s = Math.max(0, s);
            Map<String, Object> line = m.lines.get(bi);
            String res = Data.str(line, "resource");
            if (res != null && a.duration() > 0 && (resource == null || resource.isBlank() || resource.equals(res))) {
                long units = Data.lng(line, "units"), c = cap.getOrDefault(res, 0L);
                if (units > c) throw new PlatformException.Invalid("Activity " + a.id() + " of " + m.doc.number() + " needs " + units + " units of " + res + " per day but the resource has " + c + ".");
                Map<LocalDate, Long> u = used.computeIfAbsent(res, r -> new HashMap<>());
                for (int guard = 0; ; guard++) {
                    if (guard > 20000) throw new PlatformException.Invalid("Activity " + a.id() + " could not be placed within 20000 working days.");
                    boolean fits = true;
                    for (int k = s; k < s + a.duration(); k++) if (u.getOrDefault(m.cal.dateAt(k), 0L) + units > c) { fits = false; break; }
                    if (fits) break;
                    s++;
                }
                for (int k = s; k < s + a.duration(); k++) u.merge(m.cal.dateAt(k), units, Long::sum);
            }
            es[bk][bi] = s; ef[bk][bi] = s + a.duration(); done[bk][bi] = true;
        }
        List<Use> after = new ArrayList<>();
        List<Map<String, Object>> acts = new ArrayList<>(), nets = new ArrayList<>();
        for (int k = 0; k < models.size(); k++) {
            NetworkService.Model m = models.get(k);
            after.addAll(uses(m, early.get(k), es[k]));
            int fin = 0, moved = 0;
            for (int i = 0; i < m.acts.size(); i++) {
                fin = Math.max(fin, ef[k][i]);
                int delay = es[k][i] - early.get(k).es[i];
                if (delay != 0) moved++;
                Map<String, Object> l = m.lines.get(i);
                if (Data.str(l, "resource") != null) acts.add(Data.mapOf("network", m.doc.number(), "project", Data.str(m.doc.data(), "project"), "id", m.acts.get(i).id(), "name", Data.str(l, "name"), "resource", Data.str(l, "resource"), "units", Data.lng(l, "units"), "site", siteOf(m, l),
                        "plannedStart", m.cal.startDate(early.get(k).es[i], early.get(k).ef[i]).toString(), "plannedFinish", m.cal.finishDate(early.get(k).es[i], early.get(k).ef[i]).toString(), "levelledStart", m.cal.startDate(es[k][i], ef[k][i]).toString(), "levelledFinish", m.cal.finishDate(es[k][i], ef[k][i]).toString(), "delayDays", (long) delay, "applyStart", m.cal.dateAt(es[k][i]).toString()));
            }
            int origFin = early.get(k).finish;
            String finishDate = fin == 0 ? m.cal.first().toString() : m.cal.dateAt(fin - 1).toString();
            nets.add(Data.mapOf("network", m.doc.number(), "project", Data.str(m.doc.data(), "project"), "plannedFinish", origFin == 0 ? m.cal.first().toString() : m.cal.dateAt(origFin - 1).toString(), "levelledFinish", finishDate, "extendsByDays", (long) (fin - origFin), "movedActivities", (long) moved,
                    "missesTarget", m.target != null && fin > m.target));
        }
        // the proposal for apply: new start of every moved activity per network
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("before", summarise(before, resource, null, null, "scheduled as planned"));
        out.put("after", summarise(after, resource, null, null, "after levelling"));
        out.put("activities", acts); out.put("networks", nets);
        out.put("assumption", "Serial schedule generation: activities in order of late start then early start, each at the earliest day its dependencies allow and the resource has the units free on every working day of its duration; activities are not split; start constraints of the networks are kept. Applying writes the levelled start onto the moved activities.");
        return out;
    }

    /** New lines for a network after a levelling result: moved activities get their levelled start, others lose an earlier levelled start. */
    public List<Map<String, Object>> appliedLines(Map<String, Object> plan, String network, List<Map<String, Object>> lines) {
        Map<String, Map<String, Object>> mine = new HashMap<>();
        @SuppressWarnings("unchecked") List<Map<String, Object>> acts = (List<Map<String, Object>>) plan.get("activities");
        for (Map<String, Object> a : acts) if (network.equals(a.get("network"))) mine.put((String) a.get("id"), a);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            Map<String, Object> n = new LinkedHashMap<>(l);
            Map<String, Object> a = mine.get(Data.str(l, "id"));
            if (a != null && ((Long) a.get("delayDays")) != 0) n.put("levelledStart", a.get("applyStart")); else n.remove("levelledStart");
            out.add(n);
        }
        return out;
    }

}
