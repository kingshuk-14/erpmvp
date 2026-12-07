package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates a project and, optionally, its activity network from a project template (PS-001). The project and the network are created through the document engine as the user,
 * so every rule of the Project and Network documents applies to the clone and the template itself is never changed. Dates come from the start date plus the template offsets;
 * leaf budgets are the project budget times the template shares, the rounding remainder going to the largest leaf so the budgets add up exactly.
 */
@Service
public class TemplateService {
    private final DocEngine engine;

    public TemplateService(DocEngine engine) { this.engine = engine; }

    public record Request(String name, String companyCode, String currency, String costCentre, String startDate, String manager, String site, String customer, Long totalBudget, Boolean createNetwork) {}

    @Transactional
    public Map<String, Object> instantiate(String template, Request r, Principal by) {
        Doc t = engine.get("ps", PsDocTypes.TEMPLATE, template, by);
        if (!"ACTIVE".equals(t.status())) throw new PlatformException.Conflict("Template " + template + " is " + t.status() + "; only an active template creates projects.");
        if (r == null || r.name() == null || r.name().isBlank() || r.companyCode() == null || r.costCentre() == null || r.currency() == null || r.startDate() == null) throw new PlatformException.Invalid("Give the project name, company code, currency, cost centre and start date.");
        LocalDate start;
        try { start = LocalDate.parse(r.startDate()); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
        long total = r.totalBudget() == null ? 0 : r.totalBudget();
        if (total < 0) throw new PlatformException.Invalid("The budget must not be negative.");
        List<Map<String, Object>> src = Data.lines(t.data());
        List<Map<String, Object>> wbs = new ArrayList<>(), acts = new ArrayList<>();
        for (Map<String, Object> l : src) ("WBS".equals(Data.str(l, "kind")) ? wbs : acts).add(l);
        Set<String> parents = new HashSet<>();
        for (Map<String, Object> w : wbs) if (Data.str(w, "parent") != null) parents.add(Data.str(w, "parent"));
        // budgets: share x total, remainder to the largest leaf
        Map<String, Long> budget = new LinkedHashMap<>();
        long assigned = 0; String largest = null; long largestShare = -1;
        for (Map<String, Object> w : wbs) {
            String id = Data.str(w, "id");
            if (parents.contains(id)) continue;
            long share = w.get("budgetBp") == null ? 0 : Data.lng(w, "budgetBp");
            long b = java.math.BigDecimal.valueOf(total).multiply(java.math.BigDecimal.valueOf(share)).divide(java.math.BigDecimal.valueOf(10_000), 0, java.math.RoundingMode.DOWN).longValueExact();
            budget.put(id, b); assigned += b;
            if (share > largestShare) { largestShare = share; largest = id; }
        }
        long sumBp = 0; for (Map<String, Object> w : wbs) if (!parents.contains(Data.str(w, "id")) && w.get("budgetBp") != null) sumBp += Data.lng(w, "budgetBp");
        long target = java.math.BigDecimal.valueOf(total).multiply(java.math.BigDecimal.valueOf(sumBp)).divide(java.math.BigDecimal.valueOf(10_000), 0, java.math.RoundingMode.DOWN).longValueExact();
        if (largest != null && target > assigned) budget.merge(largest, target - assigned, Long::sum);
        List<Map<String, Object>> plines = new ArrayList<>();
        LocalDate end = start.plusDays(t.data().get("durationDays") == null ? 0 : Data.lng(t.data(), "durationDays"));
        for (Map<String, Object> w : wbs) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("wbs", Data.str(w, "id")); l.put("name", Data.str(w, "name"));
            if (Data.str(w, "parent") != null) l.put("parent", Data.str(w, "parent"));
            if (!parents.contains(Data.str(w, "id"))) l.put("budget", budget.get(Data.str(w, "id")));
            if (w.get("startOffset") != null || w.get("length") != null) {
                LocalDate s = start.plusDays(w.get("startOffset") == null ? 0 : Data.lng(w, "startOffset"));
                long len = w.get("length") == null ? 0 : Data.lng(w, "length");
                LocalDate f = len > 0 ? s.plusDays(len - 1) : s;
                l.put("start", s.toString()); l.put("finish", f.toString());
                if (f.isAfter(end) && t.data().get("durationDays") == null) end = f;
            }
            plines.add(l);
        }
        if (end.isBefore(start)) end = start;
        for (Map<String, Object> l : plines) if (l.get("finish") != null && LocalDate.parse((String) l.get("finish")).isAfter(end)) end = LocalDate.parse((String) l.get("finish"));
        Map<String, Object> ph = new LinkedHashMap<>();
        ph.put("name", r.name().trim()); ph.put("companyCode", r.companyCode()); ph.put("currency", r.currency()); ph.put("costCentre", r.costCentre()); ph.put("startDate", start.toString()); ph.put("endDate", end.toString());
        if (r.manager() != null) ph.put("manager", r.manager());
        if (r.site() != null) ph.put("site", r.site());
        if (r.customer() != null) ph.put("customer", r.customer());
        Doc project = engine.create("ps", PsDocTypes.PROJECT, ph, plines, by);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("project", project.number()); out.put("template", template);
        if (!acts.isEmpty() && !Boolean.FALSE.equals(r.createNetwork())) {
            List<Map<String, Object>> nlines = new ArrayList<>();
            for (Map<String, Object> a : acts) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("id", Data.str(a, "id")); l.put("name", Data.str(a, "name")); l.put("duration", Data.lng(a, "length"));
                for (String k : new String[] {"wbs", "preds", "resource"}) if (Data.str(a, k) != null) l.put(k, Data.str(a, k));
                if (a.get("units") != null) l.put("units", Data.lng(a, "units"));
                nlines.add(l);
            }
            Map<String, Object> nh = new LinkedHashMap<>();
            nh.put("project", project.number()); nh.put("name", r.name().trim() + " - schedule"); nh.put("companyCode", r.companyCode());
            if (Data.str(t.data(), "calendar") != null) nh.put("calendar", Data.str(t.data(), "calendar"));
            Doc net = engine.create("ps", PsDocTypes.NETWORK, nh, nlines, by);
            out.put("network", net.number());
        }
        return out;
    }
}
