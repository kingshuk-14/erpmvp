package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Project information system reports (PS-019, PS-042, PS-045), read only. Line items list actual cost bookings, plan lines and open commitments of any set of projects with filters and grouping (a saved variant
 * supplies default filters and grouping); the cost element report shows plan, actual and commitment by cost element and period; the hierarchy report shows the WBS tree with the columns of a variant; the margin
 * report compares billed milestone value with cost by project characteristics. The caller passes the projects the person may see.
 */
@Service
public class ProjectReportService {
    public record Filter(Set<String> types, String wbs, String costElement, LocalDate from, LocalDate to, String groupBy, String status, int limit) {}

    private final RecordStores stores;
    private final ConfigApi config;
    private final AvailabilityControl avc;
    private final PlanService plans;
    private final LabourCostService labour;

    public ProjectReportService(RecordStores stores, ConfigApi config, AvailabilityControl avc, PlanService plans, LabourCostService labour) { this.stores = stores; this.config = config; this.avc = avc; this.plans = plans; this.labour = labour; }

    private RecordStore store() { return stores.of("ps"); }

    private static Set<String> branch(Doc prj, String root) {
        Set<String> out = new java.util.LinkedHashSet<>();
        if (root == null) return out;
        out.add(root);
        boolean grew = true;
        while (grew) { grew = false; for (Map<String, Object> l : Data.lines(prj.data())) if (out.contains(Data.str(l, "parent")) && out.add(Data.str(l, "wbs"))) grew = true; }
        return out;
    }

    private static boolean in(LocalDate d, Filter f) { return d == null || ((f.from() == null || !d.isBefore(f.from())) && (f.to() == null || !d.isAfter(f.to()))); }

    private static boolean costOk(String ce, Filter f) { return f.costElement() == null || (ce != null && ce.equalsIgnoreCase(f.costElement())); }

    private List<Map<String, Object>> items(List<Doc> projects, Filter f) {
        List<Map<String, Object>> out = new ArrayList<>();
        boolean commitOn = config.bool(PsA1Config.COMMITMENTS_ENABLED, null);
        for (Doc prj : projects) {
            String p = prj.number();
            Set<String> scope = branch(prj, f.wbs());
            if (f.types().contains("ACTUAL")) for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", p).limit(200000))) {
                if (!"POSTED".equals(c.status()) || (f.status() != null && !f.status().equals(c.status()))) continue;
                String w = Data.str(c.data(), "wbs"), ce = Data.str(c.data(), "costElement");
                if ((!scope.isEmpty() && !scope.contains(w)) || !in(c.docDate(), f) || !costOk(ce, f)) continue;
                out.add(Data.mapOf("type", "ACTUAL", "project", p, "wbs", w, "date", c.docDate() == null ? "" : c.docDate().toString(), "period", c.docDate() == null ? "" : c.docDate().toString().substring(0, 7), "costElement", ce == null ? "" : ce, "amount", c.amount(), "reference", c.number(), "status", c.status()));
            }
            if (f.types().contains("PLAN")) {
                Doc plan = plans.active(p, "PLAN");
                if (plan != null) for (Map<String, Object> l : Data.lines(plan.data())) {
                    if (!"COST".equals(Data.str(l, "kind"))) continue;
                    String w = Data.str(l, "wbs"), ce = Data.str(l, "costElement"), per = Data.str(l, "period");
                    LocalDate d = LocalDate.parse(per + "-01");
                    if ((!scope.isEmpty() && !scope.contains(w)) || !in(d, f) || !costOk(ce, f)) continue;
                    out.add(Data.mapOf("type", "PLAN", "project", p, "wbs", w, "date", d.toString(), "period", per, "costElement", ce == null ? "" : ce, "amount", Data.lng(l, "amount"), "reference", plan.number(), "status", "ACTIVE"));
                }
            }
            if (f.types().contains("COMMITMENT") && commitOn) for (var c : avc.commitmentLines(p)) {
                if ((!scope.isEmpty() && !scope.contains(c.wbs())) || !in(c.expected(), f) || !costOk(c.costElement(), f)) continue;
                out.add(Data.mapOf("type", "COMMITMENT", "project", p, "wbs", c.wbs() == null ? "" : c.wbs(), "date", c.expected() == null ? "" : c.expected().toString(), "period", c.expected() == null ? "" : c.expected().toString().substring(0, 7), "costElement", c.costElement() == null ? "" : c.costElement(), "amount", c.openValue(), "reference", c.po() + "/" + c.line(), "status", "OPEN"));
            }
        }
        out.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("project"))).thenComparing(m -> String.valueOf(m.get("date"))).thenComparing(m -> String.valueOf(m.get("reference"))));
        return out;
    }

    public static Filter filter(String types, String wbs, String costElement, LocalDate from, LocalDate to, String groupBy, String status, int limit) {
        Set<String> t = new java.util.LinkedHashSet<>();
        if (types == null || types.isBlank()) t.addAll(List.of("ACTUAL", "PLAN", "COMMITMENT"));
        else for (String x : types.split(",")) { String u = x.trim().toUpperCase(Locale.ROOT); if (!List.of("ACTUAL", "PLAN", "COMMITMENT").contains(u)) throw new PlatformException.Invalid("Unknown line item type " + x + " (ACTUAL, PLAN, COMMITMENT)."); t.add(u); }
        if (groupBy != null && !List.of("costElement", "wbs", "project", "period", "type").contains(groupBy)) throw new PlatformException.Invalid("Group by costElement, wbs, project, period or type.");
        return new Filter(t, blank(wbs), blank(costElement), from, to, blank(groupBy), blank(status), limit);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    /** A variant's saved filters and grouping are the defaults; what the caller passes wins. */
    public Filter withVariant(Filter f, Doc variant) {
        if (variant == null) return f;
        return new Filter(f.types(), f.wbs(), f.costElement(), f.from(), f.to(), f.groupBy() != null ? f.groupBy() : blank(Data.str(variant.data(), "groupBy")), f.status() != null ? f.status() : blank(Data.str(variant.data(), "status")), f.limit());
    }

    public Doc variant(String code, String user, String report) {
        if (code == null || code.isBlank()) return null;
        Doc v = store().find("ref." + PsA1Types.VARIANT, code.toUpperCase(Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.NotFound("Report variant " + code + " does not exist or is switched off."));
        if (!report.equals(Data.str(v.data(), "report"))) throw new PlatformException.Invalid("Variant " + code + " is a " + Data.str(v.data(), "report") + " variant.");
        String owner = Data.str(v.data(), "owner");
        if (owner != null && !owner.equalsIgnoreCase(user)) throw new PlatformException.Forbidden("Variant " + code + " belongs to another user.");
        return v;
    }

    public Map<String, Object> lineItems(List<Doc> projects, Filter f, Doc variant) {
        List<Map<String, Object>> all = items(projects, f);
        int max = (int) Math.min(f.limit() > 0 ? f.limit() : Integer.MAX_VALUE, config.number(PsA1Config.LINE_ITEM_LIMIT, null) > 0 ? config.number(PsA1Config.LINE_ITEM_LIMIT, null) : 5000);
        boolean truncated = all.size() > max;
        List<Map<String, Object>> rows = truncated ? all.subList(0, max) : all;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projects", projects.stream().map(Doc::number).toList());
        out.put("filter", Data.mapOf("types", new ArrayList<>(f.types()), "wbs", f.wbs() == null ? "" : f.wbs(), "costElement", f.costElement() == null ? "" : f.costElement(), "from", f.from() == null ? "" : f.from().toString(), "to", f.to() == null ? "" : f.to().toString(), "groupBy", f.groupBy() == null ? "" : f.groupBy()));
        out.put("columns", variant == null || Data.str(variant.data(), "columns") == null ? List.of("type", "project", "wbs", "date", "costElement", "amount", "reference") : List.of(Data.str(variant.data(), "columns").split("\\s*,\\s*")));
        out.put("rows", rows);
        out.put("count", (long) all.size()); out.put("truncated", truncated);
        long actual = 0, plan = 0, commit = 0;
        for (Map<String, Object> r : all) { long a = (Long) r.get("amount"); switch (String.valueOf(r.get("type"))) { case "ACTUAL" -> actual += a; case "PLAN" -> plan += a; default -> commit += a; } }
        out.put("totals", Data.mapOf("actual", actual, "plan", plan, "commitment", commit));
        if (f.groupBy() != null) {
            Map<String, long[]> g = new TreeMap<>();
            for (Map<String, Object> r : all) { long[] v = g.computeIfAbsent(String.valueOf(r.get(f.groupBy())), k -> new long[3]); long a = (Long) r.get("amount"); switch (String.valueOf(r.get("type"))) { case "ACTUAL" -> v[0] += a; case "PLAN" -> v[1] += a; default -> v[2] += a; } }
            List<Object> groups = new ArrayList<>();
            g.forEach((k, v) -> groups.add(Data.mapOf("key", k, "actual", v[0], "plan", v[1], "commitment", v[2], "available", v[1] - v[0] - v[2])));
            out.put("groups", groups);
        }
        return out;
    }

    /** Plan, actual and commitment by cost element and period (PS-019). The category comes from the project cost elements configuration; unknown elements are UNMAPPED. */
    public Map<String, Object> costElements(List<Doc> projects, Filter f) {
        Filter all = new Filter(Set.of("ACTUAL", "PLAN", "COMMITMENT"), f.wbs(), f.costElement(), f.from(), f.to(), null, null, 0);
        Map<String, long[]> byKey = new TreeMap<>();
        for (Map<String, Object> r : items(projects, all)) {
            String ce = String.valueOf(r.get("costElement")).isEmpty() ? "(none)" : String.valueOf(r.get("costElement"));
            String period = f.groupBy() != null && f.groupBy().equals("none") ? "" : String.valueOf(r.get("period"));
            long[] v = byKey.computeIfAbsent(ce + "|" + period, k -> new long[3]);
            long a = (Long) r.get("amount");
            switch (String.valueOf(r.get("type"))) { case "PLAN" -> v[0] += a; case "ACTUAL" -> v[1] += a; default -> v[2] += a; }
        }
        Map<String, String> cat = new HashMap<>();
        for (Doc c : store().list(RecordStore.Query.of("ref." + PsA1Types.COST_ELEMENT).limit(1000))) cat.put(c.number().toUpperCase(Locale.ROOT), Data.str(c.data(), "category"));
        List<Object> rows = new ArrayList<>();
        long tp = 0, ta = 0, tc = 0;
        for (Map.Entry<String, long[]> e : byKey.entrySet()) {
            String[] k = e.getKey().split("\\|", -1);
            long[] v = e.getValue();
            rows.add(Data.mapOf("costElement", k[0], "category", cat.getOrDefault(k[0].toUpperCase(Locale.ROOT), "UNMAPPED"), "period", k[1], "plan", v[0], "actual", v[1], "commitment", v[2], "planVariance", v[0] - v[1], "available", v[0] - v[1] - v[2]));
            tp += v[0]; ta += v[1]; tc += v[2];
        }
        return Data.mapOf("projects", projects.stream().map(Doc::number).toList(), "commitmentsShown", config.bool(PsA1Config.COMMITMENTS_ENABLED, null), "rows", rows, "totals", Data.mapOf("plan", tp, "actual", ta, "commitment", tc, "planVariance", tp - ta, "available", tp - ta - tc));
    }

    /** The WBS tree with budget, released, plan, actual, commitment, available and used percentage rolled up; the variant chooses the columns (PS-042). */
    public Map<String, Object> hierarchy(Doc prj, Doc variant) {
        List<Map<String, Object>> lines = Data.lines(prj.data());
        Map<String, long[]> v = new LinkedHashMap<>();   // budget, released, plan, actual, commitment
        Map<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) { byCode.put(Data.str(l, "wbs"), l); v.put(Data.str(l, "wbs"), new long[5]); }
        Map<String, Long> actual = new HashMap<>(), plan = new HashMap<>(), commit = config.bool(PsA1Config.COMMITMENTS_ENABLED, null) ? avc.commitmentsByWbs(prj.number()) : new HashMap<>();
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number()).limit(200000))) if ("POSTED".equals(c.status())) actual.merge(Data.str(c.data(), "wbs"), c.amount(), Long::sum);
        Doc pl = plans.active(prj.number(), "PLAN");
        if (pl != null) for (Map<String, Object> l : Data.lines(pl.data())) if ("COST".equals(Data.str(l, "kind")) && Data.str(l, "wbs") != null) plan.merge(Data.str(l, "wbs"), Data.lng(l, "amount"), Long::sum);
        for (Map<String, Object> l : lines) {
            if (!Data.bool(l, "leaf")) continue;
            String w = Data.str(l, "wbs");
            long[] x = {l.get("budget") == null ? 0 : Data.lng(l, "budget"), l.get("released") == null ? 0 : Data.lng(l, "released"), plan.getOrDefault(w, 0L), actual.getOrDefault(w, 0L), commit.getOrDefault(w, 0L)};
            int guard = 0;
            for (String c = w; c != null && guard++ < 100; c = Data.str(byCode.get(c), "parent")) { long[] t = v.get(c); for (int i = 0; i < 5; i++) t[i] += x[i]; }
        }
        List<String> cols = variant == null || Data.str(variant.data(), "columns") == null ? List.of("budget", "plan", "actual", "commitment", "available", "usedPct") : List.of(Data.str(variant.data(), "columns").split("\\s*,\\s*"));
        List<Object> rows = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            long[] t = v.get(Data.str(l, "wbs"));
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("wbs", Data.str(l, "wbs")); r.put("name", Data.str(l, "name")); r.put("parent", Data.str(l, "parent") == null ? "" : Data.str(l, "parent")); r.put("level", level(byCode, Data.str(l, "wbs"))); r.put("status", StructureRules.statusOf(prj, l)); r.put("responsible", Data.str(l, "responsible") == null ? "" : Data.str(l, "responsible"));
            if (cols.contains("budget")) r.put("budget", t[0]);
            if (cols.contains("released")) r.put("released", t[1]);
            if (cols.contains("plan")) r.put("plan", t[2]);
            if (cols.contains("actual")) r.put("actual", t[3]);
            if (cols.contains("commitment")) r.put("commitment", t[4]);
            if (cols.contains("available")) r.put("available", t[0] - t[3] - t[4]);
            if (cols.contains("usedPct")) r.put("usedPct", t[0] == 0 ? 0.0 : Math.round((t[3] + t[4]) * 1000.0 / t[0]) / 10.0);
            rows.add(r);
        }
        return Data.mapOf("project", prj.number(), "name", Data.str(prj.data(), "name"), "currency", prj.currency(), "columns", cols, "rows", rows, "commitmentsShown", config.bool(PsA1Config.COMMITMENTS_ENABLED, null));
    }

    private static long level(Map<String, Map<String, Object>> byCode, String wbs) {
        long n = 0; int guard = 0;
        for (String c = Data.str(byCode.get(wbs), "parent"); c != null && guard++ < 100; c = Data.str(byCode.get(c), "parent")) n++;
        return n;
    }

    // ---- margin (PS-045) ------------------------------------------------------------------------------------------------------------

    static final List<String> CHARACTERISTICS = List.of("customer", "projectType", "profile", "site", "manager", "profitCentre", "status", "companyCode");

    /** Billed milestone value against cost by project characteristics; hours without a cost rate are shown and are valued only when the configuration says so. */
    public Map<String, Object> margin(List<Doc> projects, String groupBy) {
        if (groupBy != null && !CHARACTERISTICS.contains(groupBy)) throw new PlatformException.Invalid("Group by one of " + CHARACTERISTICS + ".");
        boolean valueUnrated = config.bool(PsA1Config.MARGIN_VALUE_UNRATED, null);
        long fallback = valueUnrated ? config.number(PsA1Config.MARGIN_FALLBACK_RATE, null) : 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> groups = new TreeMap<>();
        for (Doc prj : projects) {
            long revenue = 0;
            for (Doc plan : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", prj.number()).limit(100)))
                if (!"CANCELLED".equals(plan.status())) for (Map<String, Object> l : Data.lines(plan.data())) if (Boolean.TRUE.equals(l.get("billed"))) revenue += Data.lng(l, "gross");
            long booked = 0;
            for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number()).status("POSTED").limit(200000))) booked += c.amount();
            Map<String, Object> lab = labour.preview(prj.number(), null, null);
            long unbooked = ((Number) lab.get("bookableCost")).longValue(), unratedMilli = ((Number) lab.get("unratedHoursMilli")).longValue();
            long estimated = fallback > 0 ? unratedMilli * fallback / 1000 : 0;
            long cost = booked + unbooked + estimated, margin = revenue - cost;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("project", prj.number()); r.put("name", Data.str(prj.data(), "name")); r.put("currency", prj.currency());
            for (String c : CHARACTERISTICS) r.put(c, "status".equals(c) ? prj.status() : "companyCode".equals(c) ? prj.companyCode() : Data.str(prj.data(), c) == null ? "" : Data.str(prj.data(), c));
            r.put("billedValue", revenue); r.put("bookedCost", booked); r.put("unbookedLabour", unbooked); r.put("unratedHoursMilli", unratedMilli); r.put("estimatedUnratedCost", estimated); r.put("estimated", estimated > 0);
            r.put("cost", cost); r.put("margin", margin); r.put("marginBp", revenue == 0 ? null : margin * 10000 / revenue);
            rows.add(r);
            if (groupBy != null) { long[] g = groups.computeIfAbsent(prj.currency() + "|" + r.get(groupBy), k -> new long[4]); g[0] += revenue; g[1] += cost; g[2] += unratedMilli; g[3]++; }
        }
        List<Object> g = new ArrayList<>();
        groups.forEach((k, x) -> { String[] p = k.split("\\|", 2); g.add(Data.mapOf("currency", p[0], "key", p.length > 1 ? p[1] : "", "projects", x[3], "billedValue", x[0], "cost", x[1], "margin", x[0] - x[1], "marginBp", x[0] == 0 ? null : (x[0] - x[1]) * 10000 / x[0], "unratedHoursMilli", x[2])); });
        return Data.mapOf("basis", "Billed milestone value (gross of advance recovery and retention) against booked project cost plus approved timesheet hours at grade cost rates not yet booked. Revenue recognition is not part of this report.",
                "unratedPolicy", valueUnrated && fallback > 0 ? "Hours without a cost rate are valued at the configured fallback rate and marked estimated." : "Hours without a cost rate are reported and not valued.",
                "groupBy", groupBy == null ? "" : groupBy, "characteristics", CHARACTERISTICS, "rows", rows, "groups", g);
    }
}
