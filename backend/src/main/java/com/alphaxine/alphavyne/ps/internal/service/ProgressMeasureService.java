package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Progress measurement (PS-017). Each leaf WBS element has a method: MANUAL (the latest progress report, as before), ZERO_HUNDRED (0 until finished, then 100), ZERO_FIFTY_HUNDRED (50 once started),
 * MILESTONE (share of the billing milestones linked to the element that are achieved, weighted by their stage share) or EFFORT (approved hours charged to the element against its estimated hours, capped at 100).
 * Elements roll up to their parents weighted by the element weight (the budget when blank, else 1). With {@code ps.progress.methods_enabled} off every element is measured as MANUAL, so nothing changes.
 * An element that cannot be measured by its method (no milestone, no estimate) is reported with the reason and counts as 0, never invented. The result can be recorded as an ordinary progress report,
 * which is what earned value uses. Percentages are basis points.
 */
@Service
public class ProgressMeasureService {
    private final RecordStores stores;
    private final LabourHoursApi hours;
    private final ConfigApi config;

    public ProgressMeasureService(RecordStores stores, LabourHoursApi hours, ConfigApi config) { this.stores = stores; this.hours = hours; this.config = config; }

    private RecordStore store() { return stores.of("ps"); }

    private static LocalDate date(String s) { return s == null ? null : LocalDate.parse(s); }

    public Map<String, Object> measure(String project, LocalDate asOf) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        boolean methods = config.bool(PsB1.CFG_PROGRESS_METHODS, prj.companyCode());
        Map<String, Long> manual = new HashMap<>();
        List<Doc> reports = new ArrayList<>(store().list(RecordStore.Query.of(PsDocTypes.PROGRESS).data("project", project).limit(10000)));
        reports.sort(Comparator.comparing((Doc r) -> Data.str(r.data(), "asOf")).thenComparing(Doc::number));
        for (Doc r : reports) { if (LocalDate.parse(Data.str(r.data(), "asOf")).isAfter(asOf)) continue; for (Map<String, Object> l : Data.lines(r.data())) manual.put(Data.str(l, "wbs"), Data.lng(l, "percentBp")); }
        Map<String, long[]> milestones = new HashMap<>();   // wbs -> {achievedBp, totalBp}
        for (Doc bp : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", project).status("ACTIVE").limit(10)))
            for (Map<String, Object> l : Data.lines(bp.data())) {
                String w = Data.str(l, "wbs"); if (w == null) continue;
                long share = Math.max(1, Data.lng(l, "percentBp"));
                long[] m = milestones.computeIfAbsent(w, k -> new long[2]);
                m[1] += share; if (Boolean.TRUE.equals(l.get("achieved")) && (Data.str(l, "achievedOn") == null || !LocalDate.parse(Data.str(l, "achievedOn")).isAfter(asOf))) m[0] += share;
            }
        Map<String, Long> workedMilli = new HashMap<>();
        if (methods) for (LabourHoursApi.Entry e : hours.approvedHours(project, null, asOf)) {
            if (!project.equals(LabourCostService.projectOf(e.activity()))) continue;
            String w = LabourCostService.wbsOf(e.activity());
            if (w != null) workedMilli.merge(w, e.hoursMilli(), Long::sum);
        }
        List<Map<String, Object>> lines = Data.lines(prj.data());
        Map<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) byCode.put(Data.str(l, "wbs"), l);
        Map<String, double[]> roll = new LinkedHashMap<>();   // wbs -> {sum(weight*bp), sum(weight)}
        for (String c : byCode.keySet()) roll.put(c, new double[2]);
        List<Map<String, Object>> leafRows = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            if (!Data.bool(l, "leaf")) continue;
            String w = Data.str(l, "wbs"), status = Data.str(l, "status");
            String method = !methods || Data.str(l, "progressMethod") == null ? "MANUAL" : Data.str(l, "progressMethod");
            LocalDate as = date(Data.str(l, "actualStart")), af = date(Data.str(l, "actualFinish"));
            boolean finished = (af != null && !af.isAfter(asOf)) || "TECO".equals(status) || "CLSD".equals(status), started = as != null && !as.isAfter(asOf);
            long bp = 0; String reason = null;
            switch (method) {
                case "ZERO_HUNDRED" -> bp = finished ? 10000 : 0;
                case "ZERO_FIFTY_HUNDRED" -> bp = finished ? 10000 : started ? 5000 : 0;
                case "MILESTONE" -> { long[] m = milestones.get(w); if (m == null) reason = "NO_MILESTONE_LINKED"; else bp = m[0] * 10000 / m[1]; }
                case "EFFORT" -> { long est = Data.lng(l, "estimatedHours"); if (est <= 0) reason = "NO_ESTIMATE"; else bp = Math.min(10000, workedMilli.getOrDefault(w, 0L) * 10000 / (est * 1000)); }
                default -> { Long r = manual.get(w); if (r == null) reason = "NO_PROGRESS_REPORT"; else bp = r; }
            }
            long weight = l.get("weight") != null && Data.lng(l, "weight") > 0 ? Data.lng(l, "weight") : l.get("budget") != null && Data.lng(l, "budget") > 0 ? Data.lng(l, "budget") : 1;
            for (String p = w; p != null && roll.containsKey(p); p = Data.str(byCode.get(p), "parent")) { roll.get(p)[0] += (double) weight * bp; roll.get(p)[1] += weight; }
            leafRows.add(Data.mapOf("wbs", w, "name", Data.str(l, "name"), "method", method, "weight", weight, "percentBp", bp, "reason", reason));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            double[] r = roll.get(Data.str(l, "wbs"));
            rows.add(Data.mapOf("wbs", Data.str(l, "wbs"), "name", Data.str(l, "name"), "parent", Data.str(l, "parent") == null ? "" : Data.str(l, "parent"), "leaf", Data.bool(l, "leaf"), "percentBp", r[1] == 0 ? 0L : Math.round(r[0] / r[1])));
        }
        double tw = 0, ts = 0;
        for (Map<String, Object> l : lines) if (Data.str(l, "parent") == null) { double[] r = roll.get(Data.str(l, "wbs")); tw += r[1]; ts += r[0]; }
        return Data.mapOf("project", project, "asOf", asOf.toString(), "methodsEnabled", methods, "leaves", leafRows, "elements", rows, "projectPercentBp", tw == 0 ? 0L : Math.round(ts / tw),
                "note", methods ? "Weights are the element weight, else its budget, else 1. Elements with a reason count as 0." : "ps.progress.methods_enabled is off: every element is measured as MANUAL (the latest progress report).");
    }

    /** The lines of a progress report holding the measured leaf percentages (elements that could not be measured by their method are left out, not set to 0). */
    public List<Map<String, Object>> reportLines(Map<String, Object> measured) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : (List<?>) measured.get("leaves")) {
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
            if (m.get("reason") == null) out.add(Data.mapOf("wbs", m.get("wbs"), "percentBp", m.get("percentBp")));
        }
        return out;
    }
}
