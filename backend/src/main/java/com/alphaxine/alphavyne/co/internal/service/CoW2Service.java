package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Gap wave 2 Controlling reads: CO-058 a plan against the actual by quarter or week; CO-011 plan and actual rolled up a cost-centre group hierarchy and the check against the standard hierarchy; CO-057 a planned
 * allocation (an allocation cycle run on the lines of a plan). Nothing here writes; the caller saves a planned allocation as a draft plan through the document engine.
 */
@Service
public class CoW2Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final PlanningService planning;

    public CoW2Service(RecordStores stores, ConfigApi config, PlanningService planning) { this.stores = stores; this.config = config; this.planning = planning; }

    private RecordStore store() { return stores.of("co"); }

    private Doc plan(String company, String number) {
        Doc p = store().find(CoDocTypes.PLAN, number).orElseThrow(() -> new PlatformException.NotFound("Plan " + number + " does not exist."));
        if (!company.equals(p.companyCode())) throw new PlatformException.Invalid("Plan " + number + " belongs to company code " + p.companyCode() + ".");
        return p;
    }

    @SuppressWarnings("unchecked")
    private static long month(Map<String, Object> line, int m) { return ((Number) ((List<Object>) line.get("months")).get(m - 1)).longValue(); }

    // ---- CO-058 -----------------------------------------------------------------------------------------------------------------------------

    /**
     * The plan of a year against the actual by QUARTER (calendar quarters of the plan year) or WEEK (ISO weeks; the monthly plan is spread over the calendar days of its month, the rounding remainder on the last day).
     * Variance = actual less plan (positive is an overspend). Optionally one cost centre.
     */
    public Map<String, Object> planPeriods(String company, String planNumber, String granularity, String costCentre) {
        Doc p = plan(company, planNumber);
        int year = Integer.parseInt(Data.str(p.data(), "year"));
        boolean weekly = "WEEK".equalsIgnoreCase(granularity);
        if (!weekly && !"QUARTER".equalsIgnoreCase(granularity)) throw new PlatformException.Invalid("Granularity is QUARTER or WEEK.");
        long[] planMonth = new long[13];
        for (Map<String, Object> l : Data.lines(p.data())) {
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(Data.str(l, "costCentre"))) continue;
            for (int m = 1; m <= 12; m++) planMonth[m] += month(l, m);
        }
        Map<String, long[]> rows = new TreeMap<>();   // label -> {plan, actual}
        if (!weekly) {
            for (int m = 1; m <= 12; m++) rows.computeIfAbsent("Q" + ((m - 1) / 3 + 1), k -> new long[2])[0] += planMonth[m];
        } else {
            for (int m = 1; m <= 12; m++) {
                YearMonth ym = YearMonth.of(year, m);
                int days = ym.lengthOfMonth();
                long base = planMonth[m] / days, rest = planMonth[m] - base * days;
                for (int d = 1; d <= days; d++) rows.computeIfAbsent(weekLabel(ym.atDay(d)), k -> new long[2])[0] += base + (d == days ? rest : 0);
            }
        }
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(500_000))) {
            LocalDate d = a.docDate();
            if (d == null || d.getYear() != year) continue;
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(Data.str(a.data(), "costCentre"))) continue;
            rows.computeIfAbsent(weekly ? weekLabel(d) : "Q" + ((d.getMonthValue() - 1) / 3 + 1), k -> new long[2])[1] += a.amount();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        long cp = 0, ca = 0;
        for (var e : rows.entrySet()) {
            cp += e.getValue()[0]; ca += e.getValue()[1];
            out.add(Data.mapOf("period", e.getKey(), "plan", e.getValue()[0], "actual", e.getValue()[1], "variance", e.getValue()[1] - e.getValue()[0], "cumulativePlan", cp, "cumulativeActual", ca));
        }
        return Data.mapOf("plan", planNumber, "year", (long) year, "granularity", weekly ? "WEEK" : "QUARTER", "costCentre", costCentre, "currency", p.currency(), "rows", out, "plan_total", cp, "actual_total", ca,
                "note", "Actual is every posted cost-centre actual of the year, allocations and settlements included. A week label is its ISO week-based year and number, so the last days of December can sit in week 1 of the next year.");
    }

    static String weekLabel(LocalDate d) { return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + String.format("%02d", d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)); }

    // ---- CO-011 -----------------------------------------------------------------------------------------------------------------------------

    private Doc hierarchy(String number) {
        Doc h = store().find(CoDocTypes.HIERARCHY, number).orElseThrow(() -> new PlatformException.NotFound("Hierarchy " + number + " does not exist."));
        if (!"COST_CENTRE".equals(Data.str(h.data(), "hierarchyKind"))) throw new PlatformException.Invalid("Hierarchy " + number + " is not a cost-centre hierarchy.");
        return h;
    }

    @SuppressWarnings("unchecked")
    private Map<String, long[]> byCostCentre(String company, String planNumber, String from, String to) {
        Map<String, long[]> out = new TreeMap<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) planning.variance(company, planNumber, from, to, null).get("rows")) out.put(Data.str(r, "costCentre"), new long[] {Data.lng(r, "budget"), Data.lng(r, "actual")});
        return out;
    }

    /** Plan (budget) and actual of the months asked for rolled up every node of a cost-centre hierarchy; cost centres with plan or actual that sit nowhere in the hierarchy are listed apart. */
    public Map<String, Object> groupRollup(String company, String hierarchyNumber, String planNumber, String from, String to) {
        Doc h = hierarchy(hierarchyNumber);
        Map<String, long[]> leaf = byCostCentre(company, planNumber, from, to);
        List<Map<String, Object>> lines = Data.lines(h.data());
        Map<String, String> parent = new LinkedHashMap<>();
        Map<String, long[]> own = new LinkedHashMap<>(), total = new LinkedHashMap<>();
        Set<String> placed = new HashSet<>();
        for (Map<String, Object> l : lines) {
            String node = Data.str(l, "node"), m = Data.str(l, "member");
            parent.put(node, Data.str(l, "parent") == null ? "" : Data.str(l, "parent"));
            long[] v = m == null ? new long[2] : leaf.getOrDefault(m, new long[2]);
            own.put(node, v.clone()); total.put(node, v.clone());
            if (m != null) placed.add(m);
        }
        for (Map<String, Object> l : lines) {
            String p = parent.get(Data.str(l, "node")); int guard = 0;
            long[] v = own.get(Data.str(l, "node"));
            while (!p.isEmpty() && guard++ <= lines.size()) { long[] t = total.get(p); t[0] += v[0]; t[1] += v[1]; p = parent.getOrDefault(p, ""); }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            String n = Data.str(l, "node"); long[] t = total.get(n), o = own.get(n);
            rows.add(Data.mapOf("node", n, "name", Data.str(l, "name"), "parent", parent.get(n), "member", Data.str(l, "member"), "ownBudget", o[0], "ownActual", o[1], "budget", t[0], "actual", t[1], "variance", t[1] - t[0],
                    "variancePct", t[0] > 0 ? Math.round((t[1] - t[0]) * 10000.0 / t[0]) : null));
        }
        List<Map<String, Object>> missing = new ArrayList<>();
        long mb = 0, ma = 0;
        for (var e : leaf.entrySet()) if (!placed.contains(e.getKey()) && (e.getValue()[0] != 0 || e.getValue()[1] != 0)) { missing.add(Data.mapOf("costCentre", e.getKey(), "budget", e.getValue()[0], "actual", e.getValue()[1])); mb += e.getValue()[0]; ma += e.getValue()[1]; }
        return Data.mapOf("hierarchy", hierarchyNumber, "plan", planNumber, "rows", rows, "notInHierarchy", missing, "notInHierarchyBudget", mb, "notInHierarchyActual", ma);
    }

    /** The cost centres with plan or actual in the plan year that are not members of the standard hierarchy of the company (co.hierarchy.standard). Refuses while none is chosen. */
    public Map<String, Object> standardCheck(String company, String planNumber) {
        String std = config.string(CoW2.CFG_STANDARD_HIERARCHY, company);
        if (std == null || std.isBlank()) throw new PlatformException.Invalid("No standard hierarchy is chosen (" + CoW2.CFG_STANDARD_HIERARCHY + " is blank).");
        Doc h = hierarchy(std.trim());
        Set<String> members = new HashSet<>();
        for (Map<String, Object> l : Data.lines(h.data())) if (Data.str(l, "member") != null) members.add(Data.str(l, "member"));
        List<Map<String, Object>> out = new ArrayList<>();
        for (var e : byCostCentre(company, planNumber, null, null).entrySet()) if (!members.contains(e.getKey()) && (e.getValue()[0] != 0 || e.getValue()[1] != 0)) out.add(Data.mapOf("costCentre", e.getKey(), "budget", e.getValue()[0], "actual", e.getValue()[1]));
        return Data.mapOf("standardHierarchy", std.trim(), "active", "ACTIVE".equals(h.status()), "plan", planNumber, "outside", out, "count", (long) out.size());
    }

    // ---- CO-057 -----------------------------------------------------------------------------------------------------------------------------

    private static long[] shares(Doc cycle, long total, List<Map<String, Object>> receivers) {
        String basis = Data.str(cycle.data(), "basis") == null ? "WEIGHT" : Data.str(cycle.data(), "basis");
        int n = receivers.size();
        long[] out = new long[n];
        if ("STAT_KEY".equals(basis)) throw new PlatformException.Invalid("Cycle " + cycle.number() + " shares by a statistical key figure; a plan has no posted key figure values, so it cannot be allocated in the plan.");
        if ("FIXED".equals(basis)) {
            long sum = 0;
            for (int i = 0; i < n; i++) { out[i] = Data.lng(receivers.get(i), "fixedAmount"); sum += out[i]; }
            if (sum > total) throw new PlatformException.Invalid("The fixed amounts of " + cycle.number() + " (" + sum + ") exceed what the sender holds in the plan (" + total + ").");
            return out;
        }
        long tw = 0;
        long[] w = new long[n];
        for (int i = 0; i < n; i++) { w[i] = Data.lng(receivers.get(i), "weight"); tw += w[i]; }
        if ("PERCENT".equals(basis) && tw != 10_000) throw new PlatformException.Invalid("The shares of " + cycle.number() + " must total 10000 basis points, not " + tw + ".");
        if (tw <= 0) throw new PlatformException.Invalid("No receiver of " + cycle.number() + " has a share.");
        long left = total; int last = -1;
        for (int i = 0; i < n; i++) if (w[i] > 0) last = i;
        for (int i = 0; i < n; i++) {
            if (w[i] <= 0) continue;
            long s = i == last ? left : BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(w[i])).divide(BigDecimal.valueOf(tw), 0, RoundingMode.HALF_UP).longValueExact();
            out[i] = s; left -= s;
        }
        return out;
    }

    /**
     * Runs the named allocation cycles, in the order given, on the lines of a plan for every month: the sender's planned cost (the elements in the cycle's range) is moved to the receivers, as a secondary element for an
     * assessment and with the original element for a distribution or reposting. Returns the moves, the credits at the senders and the lines of the resulting plan (header and lines, ready for the document engine); nothing is saved.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> planAllocation(String company, String planNumber, List<String> cycleNumbers) {
        Doc p = plan(company, planNumber);
        if (cycleNumbers == null || cycleNumbers.isEmpty()) throw new PlatformException.Invalid("Name at least one allocation cycle.");
        Map<String, long[]> cell = new TreeMap<>();   // cost centre \0 element -> months 1..12
        for (Map<String, Object> l : Data.lines(p.data())) { long[] a = cell.computeIfAbsent(Data.str(l, "costCentre") + "\u0000" + Data.str(l, "costElement"), k -> new long[13]); for (int m = 1; m <= 12; m++) a[m] += month(l, m); }
        List<Map<String, Object>> moves = new ArrayList<>();
        for (String num : cycleNumbers) {
            Doc cycle = store().find(CoDocTypes.CYCLE, num.trim()).orElseThrow(() -> new PlatformException.NotFound("Allocation cycle " + num + " does not exist."));
            if (!"ACTIVE".equals(cycle.status())) throw new PlatformException.Invalid("Allocation cycle " + cycle.number() + " is switched off.");
            String method = Data.str(cycle.data(), "method");
            boolean distribution = "DISTRIBUTION".equals(method) || "REPOSTING".equals(method);
            String from = Data.str(cycle.data(), "elementFrom"), to = Data.str(cycle.data(), "elementTo");
            List<String> senders = new ArrayList<>(List.of(Data.str(cycle.data(), "senderCostCentre")));
            if (Data.str(cycle.data(), "additionalSenders") != null) for (String s : Data.str(cycle.data(), "additionalSenders").split(",")) if (!s.trim().isEmpty()) senders.add(s.trim());
            List<Map<String, Object>> receivers = Data.lines(cycle.data());
            for (int m = 1; m <= 12; m++) for (String sender : senders) {
                Map<String, Long> byElement = new TreeMap<>();
                for (var e : cell.entrySet()) {
                    String[] k = e.getKey().split("\u0000", 2);
                    if (!k[0].equals(sender) || e.getValue()[m] == 0) continue;
                    if ((from != null && k[1].compareTo(from) < 0) || (to != null && k[1].compareTo(to) > 0)) continue;
                    if (distribution && k[1].startsWith("ALLOCATION_")) continue;
                    byElement.merge(k[1], e.getValue()[m], Long::sum);
                }
                if (distribution) {
                    for (var e : byElement.entrySet()) {
                        if (e.getValue() <= 0) continue;
                        long[] sh = shares(cycle, e.getValue(), receivers); long sum = 0;
                        for (int i = 0; i < sh.length; i++) if (sh[i] != 0) { String rc = Data.str(receivers.get(i), "receiverCostCentre"); cell.computeIfAbsent(rc + "\u0000" + e.getKey(), k -> new long[13])[m] += sh[i]; sum += sh[i]; moves.add(Data.mapOf("cycle", cycle.number(), "month", (long) m, "sender", sender, "costCentre", rc, "costElement", e.getKey(), "amount", sh[i])); }
                        cell.get(sender + "\u0000" + e.getKey())[m] -= sum;
                        moves.add(Data.mapOf("cycle", cycle.number(), "month", (long) m, "sender", sender, "costCentre", sender, "costElement", e.getKey(), "amount", -sum));
                    }
                } else {
                    long total = byElement.values().stream().mapToLong(Long::longValue).sum();
                    if (total <= 0) continue;
                    long[] sh = shares(cycle, total, receivers); long sum = 0;
                    for (int i = 0; i < sh.length; i++) if (sh[i] != 0) { String rc = Data.str(receivers.get(i), "receiverCostCentre"); cell.computeIfAbsent(rc + "\u0000ALLOCATION_IN", k -> new long[13])[m] += sh[i]; sum += sh[i]; moves.add(Data.mapOf("cycle", cycle.number(), "month", (long) m, "sender", sender, "costCentre", rc, "costElement", "ALLOCATION_IN", "amount", sh[i])); }
                    cell.computeIfAbsent(sender + "\u0000ALLOCATION_OUT", k -> new long[13])[m] -= sum;
                    moves.add(Data.mapOf("cycle", cycle.number(), "month", (long) m, "sender", sender, "costCentre", sender, "costElement", "ALLOCATION_OUT", "amount", -sum));
                }
            }
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        for (var e : cell.entrySet()) {
            String[] k = e.getKey().split("\u0000", 2);
            for (int m = 1; m <= 12; m++) {
                long v = e.getValue()[m];
                if (v == 0) continue;
                if (v < 0 && !k[1].startsWith("ALLOCATION_")) throw new PlatformException.Invalid("The allocation would leave " + k[0] + " / " + k[1] + " negative in month " + m + "; check the cycle order and elements.");
                lines.add(v > 0 ? Data.mapOf("costCentre", k[0], "costElement", k[1], "fixed", v, "fromMonth", (long) m, "toMonth", (long) m) : Data.mapOf("costCentre", k[0], "costElement", k[1], "credit", -v, "fromMonth", (long) m, "toMonth", (long) m));
            }
        }
        if (moves.isEmpty()) throw new PlatformException.Invalid("The cycles move nothing on this plan: the senders have no planned cost in the ranges.");
        Map<String, Object> header = Data.mapOf("name", "Planned allocation of " + planNumber, "companyCode", company, "year", Data.str(p.data(), "year"), "planKind", Data.str(p.data(), "planKind"), "currency", p.currency(), "basedOn", planNumber);
        long moved = moves.stream().filter(x -> Data.lng(x, "amount") > 0).mapToLong(x -> Data.lng(x, "amount")).sum();
        return Data.mapOf("plan", planNumber, "cycles", cycleNumbers, "moves", moves, "moved", moved, "header", header, "lines", lines, "saved", false, "enabled", config.bool(CoW2.CFG_PLAN_ALLOCATION, company));
    }

    /** CO-001: the active controlling areas with their company codes. */
    public Map<String, Object> areas() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc a : stores.of("co").list(RecordStore.Query.of("ref." + CoW2.AREA).status("ACTIVE").limit(500)))
            rows.add(new LinkedHashMap<>(Data.mapOf("area", a.number(), "name", Data.str(a.data(), "name"), "currency", Data.str(a.data(), "currency"), "companyCodes", Data.str(a.data(), "companyCodes"), "fiscalYearVariant", Data.str(a.data(), "fiscalYearVariant"))));
        return Data.mapOf("rows", rows, "note", "Cost centres, orders and plans are still kept per company code; the area groups company codes that share a currency.");
    }
}
