package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Cost element groups (CO-009), user-defined cost reports on them (CO-063, rows are groups, columns plan, actual, variance) and the budget holder's own view (CO-065). Groups are reference data; a member is an
 * element code, a range FROM-TO (inclusive, compared as text, the way cost elements are numbered) or {@code =OTHERGROUP}. A cycle of groups is refused. Actual elements that fall in no row are shown in an "(other)" row,
 * so the columns always add up to the total of the selection. Access by responsibility (CO-007): with {@code co.access.by_responsibility} on, a person without {@code co.access.all} sees cost-centre actuals
 * only of the cost centres whose responsible person (cost-centre assignment) they are.
 */
@Service
public class CoReportsB1Service {
    private final RecordStores stores;
    private final ConfigApi config;

    public CoReportsB1Service(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("co"); }

    /** True when the element is in the group; throws on an unknown group or a cycle. */
    public boolean inGroup(String group, String element) { return inGroup(group, element, new HashSet<>()); }

    private boolean inGroup(String group, String element, Set<String> path) {
        Doc g = store().find("ref." + CoB1.CE_GROUP, group.toUpperCase(java.util.Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.Invalid("Cost element group " + group + " does not exist or is switched off."));
        if (!path.add(g.number())) throw new PlatformException.Invalid("Cost element groups refer to each other in a circle at " + g.number() + ".");
        try {
            for (String t : Data.str(g.data(), "members").split(",")) {
                String m = t.trim();
                if (m.isEmpty()) continue;
                if (m.startsWith("=")) { if (inGroup(m.substring(1).trim(), element, path)) return true; }
                else if (m.contains("-")) { String[] r = m.split("-", 2); if (element.compareTo(r[0].trim()) >= 0 && element.compareTo(r[1].trim()) <= 0) return true; }
                else if (m.equals(element)) return true;
            }
            return false;
        } finally { path.remove(g.number()); }
    }

    public static String validateMembers(String members) {
        for (String t : members.split(",")) {
            String m = t.trim();
            if (m.isEmpty()) return "A member is empty (check the commas).";
            if (m.startsWith("=")) { if (m.length() < 2) return "A group reference is empty."; continue; }
            if (m.contains("-")) { String[] r = m.split("-", 2); if (r[0].isBlank() || r[1].isBlank()) return "The range " + m + " needs both ends."; if (r[0].trim().compareTo(r[1].trim()) > 0) return "The range " + m + " runs backwards."; }
        }
        return null;
    }

    private long[] planAndActual(String company, int year, String plan, String cc, int fromM, int toM, String group, Set<String> claimed, List<Map<String, Object>> otherOut, boolean other) {
        long planned = 0, actual = 0;
        for (Doc p : store().list(RecordStore.Query.of(CoDocTypes.PLAN).company(company).status("APPROVED").limit(1000))) {
            if (plan != null ? !plan.equals(p.number()) : !String.valueOf(year).equals(Data.str(p.data(), "year")) && Data.lng(p.data(), "year") != year) continue;
            for (Map<String, Object> l : Data.lines(p.data())) {
                if (cc != null && !cc.equals(Data.str(l, "costCentre"))) continue;
                String el = Data.str(l, "costElement");
                if (other ? claimed.contains(el) : !inGroup(group, el)) continue;
                if (!other) claimed.add(el);
                List<?> months = (List<?>) l.get("months");
                if (months != null) for (int m = fromM; m <= toM; m++) planned += ((Number) months.get(m - 1)).longValue();
            }
        }
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(500000))) {
            if (a.docDate().getYear() != year || a.docDate().getMonthValue() < fromM || a.docDate().getMonthValue() > toM) continue;
            if (cc != null && !cc.equals(Data.str(a.data(), "costCentre"))) continue;
            String el = Data.str(a.data(), "costElement");
            if (other ? claimed.contains(el) : !inGroup(group, el)) continue;
            actual += a.amount();
        }
        return new long[] {planned, actual};
    }

    /** Runs a report definition (or an ad-hoc list of groups). Parameters override the definition. */
    public Map<String, Object> run(String company, String definition, String groupsCsv, Integer year, String costCentre, Integer fromMonth, Integer toMonth, Principal by) {
        Doc def = definition == null || definition.isBlank() ? null : store().find("ref." + CoB1.REPORT_DEF, definition.toUpperCase(java.util.Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.NotFound("Report definition " + definition + " does not exist."));
        if (def != null) { String owner = Data.str(def.data(), "owner"); if (owner != null && by != null && !owner.equals(by.username()) && !by.has(CoB1.P_ACCESS_ALL)) throw new PlatformException.NotFound("Report definition " + definition + " does not exist."); }
        String groups = groupsCsv != null && !groupsCsv.isBlank() ? groupsCsv : def == null ? null : Data.str(def.data(), "groups");
        if (groups == null) throw new PlatformException.Invalid("Name a report definition or the cost element groups.");
        int y = year != null ? year : def != null && def.data().get("year") != null ? (int) Data.lng(def.data(), "year") : 0;
        if (y == 0) throw new PlatformException.Invalid("Give the year.");
        String cc = costCentre != null && !costCentre.isBlank() ? costCentre : def == null ? null : Data.str(def.data(), "costCentre");
        int fm = fromMonth != null ? fromMonth : def != null && def.data().get("fromMonth") != null ? (int) Data.lng(def.data(), "fromMonth") : 1;
        int tm = toMonth != null ? toMonth : def != null && def.data().get("toMonth") != null ? (int) Data.lng(def.data(), "toMonth") : 12;
        if (fm < 1 || tm > 12 || fm > tm) throw new PlatformException.Invalid("The months must satisfy 1 <= from <= to <= 12.");
        String plan = def == null ? null : Data.str(def.data(), "plan");
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<String> claimed = new HashSet<>();
        long tp = 0, ta = 0;
        for (String g : groups.split(",")) {
            if (g.isBlank()) continue;
            long[] v = planAndActual(company, y, plan, cc, fm, tm, g.trim(), claimed, null, false);
            rows.add(Data.mapOf("group", g.trim().toUpperCase(java.util.Locale.ROOT), "plan", v[0], "actual", v[1], "variance", v[1] - v[0]));
            tp += v[0]; ta += v[1];
        }
        long[] o = planAndActual(company, y, plan, cc, fm, tm, null, claimed, null, true);
        rows.add(Data.mapOf("group", "(other)", "plan", o[0], "actual", o[1], "variance", o[1] - o[0]));
        tp += o[0]; ta += o[1];
        return Data.mapOf("company", company, "year", y, "fromMonth", fm, "toMonth", tm, "costCentre", cc, "definition", def == null ? null : def.number(), "rows", rows, "totalPlan", tp, "totalActual", ta, "totalVariance", ta - tp,
                "note", "An element counts in the first group (in the order given) that holds it. Plan = the approved plan's monthly amounts; actual = posted cost-centre actuals, allocations included. (other) holds elements in no group.");
    }

    public String csv(Map<String, Object> report) {
        StringBuilder b = new StringBuilder("group,plan,actual,variance\n");
        for (Object o : (List<?>) report.get("rows")) { @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) o; b.append(r.get("group")).append(',').append(r.get("plan")).append(',').append(r.get("actual")).append(',').append(r.get("variance")).append('\n'); }
        return b.toString();
    }

    /** Cost centres the person is responsible for, with plan, actual and what is left for the year (CO-065). */
    public Map<String, Object> budgetHolder(String company, int year, Principal by) {
        List<Map<String, Object>> rows = new ArrayList<>();
        long tp = 0, ta = 0;
        for (Doc cc : store().list(RecordStore.Query.of("ref." + CoDocTypes.CC_ASSIGNMENT).status("ACTIVE").limit(10000))) {
            if (!by.username().equalsIgnoreCase(Data.str(cc.data(), "responsible"))) continue;
            long plan = 0, actual = 0;
            for (Doc p : store().list(RecordStore.Query.of(CoDocTypes.PLAN).company(company).status("APPROVED").limit(1000))) {
                if (!String.valueOf(year).equals(Data.str(p.data(), "year")) && Data.lng(p.data(), "year") != year) continue;
                if ("FORECAST".equalsIgnoreCase(Data.str(p.data(), "planKind"))) continue;
                for (Map<String, Object> l : Data.lines(p.data())) if (cc.number().equals(Data.str(l, "costCentre"))) plan += Data.lng(l, "total");
            }
            for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").data("costCentre", cc.number()).limit(200000))) if (a.docDate().getYear() == year) actual += a.amount();
            rows.add(Data.mapOf("costCentre", cc.number(), "name", Data.str(cc.data(), "name"), "plan", plan, "actual", actual, "available", plan - actual, "usedBp", plan == 0 ? null : actual * 10000 / plan));
            tp += plan; ta += actual;
        }
        return Data.mapOf("company", company, "year", year, "user", by.username(), "rows", rows, "totalPlan", tp, "totalActual", ta, "totalAvailable", tp - ta,
                "note", "Cost centres are those whose responsible person (cost-centre assignment) is you. Plan is the approved budget plans of the year.");
    }

    /** CO-007: may this person see the cost-centre document? */
    public boolean visible(Doc d, Principal by) {
        if (by == null || !config.bool(CoB1.CFG_BY_RESPONSIBILITY, d.companyCode()) || by.has(CoB1.P_ACCESS_ALL)) return true;
        String cc = Data.str(d.data(), "costCentre");
        if (cc == null) return true;
        return store().find("ref." + CoDocTypes.CC_ASSIGNMENT, cc).map(x -> by.username().equalsIgnoreCase(Data.str(x.data(), "responsible"))).orElse(false);
    }
}
