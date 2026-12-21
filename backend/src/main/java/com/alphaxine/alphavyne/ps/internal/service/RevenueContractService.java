package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Rules of a revenue contract / performance obligation (A-1301): what each recognition method needs, milestone weights, estimate revisions. No amount is recognised here; see {@link ResultsAnalysisService}. */
@Service
public class RevenueContractService {
    private final RecordStores stores;

    public RevenueContractService(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("ps"); }

    Doc beforeSave(Doc d) {
        List<String> e = new ArrayList<>();
        String method = Data.str(d.data(), "method");
        Map<String, Object> h = d.data();
        if (Data.lng(h, "transactionPrice") <= 0) e.add("The transaction price must be greater than zero.");
        String start = Data.str(h, "startDate"), end = Data.str(h, "endDate");
        if (end != null && LocalDate.parse(end).isBefore(LocalDate.parse(start))) e.add("The end of performance is before its start.");
        List<Map<String, Object>> lines = Data.lines(h);
        switch (method) {
            case "RATABLE" -> { if (end == null) e.add("A ratable contract needs the end of performance."); }
            case "COST_TO_COST" -> { if (Data.str(h, "project") == null) e.add("The cost-to-cost method measures the cost of a project: name it."); if (h.get("estTotalCost") == null || Data.lng(h, "estTotalCost") <= 0) e.add("The cost-to-cost method needs the estimated total cost."); }
            case "INPUT_HOURS" -> { if (Data.str(h, "project") == null) e.add("The hours method measures the hours of a project: name it."); if (h.get("estTotalHours") == null || Data.lng(h, "estTotalHours") <= 0) e.add("The hours method needs the estimated total hours."); }
            case "MILESTONE" -> {
                long w = lines.stream().mapToLong(l -> Data.lng(l, "weightBp")).sum();
                if (lines.isEmpty()) e.add("A milestone contract needs its milestones."); else if (w != 10000) e.add("The milestone shares must total 10000 basis points (they total " + w + ").");
            }
            default -> { }
        }
        if (!"MILESTONE".equals(method) && !lines.isEmpty()) e.add("Only the milestone method has milestone lines.");
        String project = Data.str(h, "project");
        if (project != null) {
            Doc prj = store().find(PsDocTypes.PROJECT, project).orElse(null);
            if (prj == null) e.add("Project " + project + " does not exist.");
            else {
                if (!d.currency().equals(prj.currency())) e.add("The contract currency differs from the project currency " + prj.currency() + ".");
                if (!d.companyCode().equals(prj.companyCode())) e.add("The project belongs to company " + prj.companyCode() + ".");
                if (Data.str(h, "wbs") != null && Data.lines(prj.data()).stream().noneMatch(w -> Data.str(h, "wbs").equals(Data.str(w, "wbs")))) e.add("WBS element " + Data.str(h, "wbs") + " does not exist on the project.");
            }
        } else if (Data.str(h, "wbs") != null) e.add("A WBS element needs a project.");
        if (!e.isEmpty()) throw new PlatformException.Invalid(e);
        return d;
    }

    Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        switch (action) {
            case "achieve" -> {
                if (!"MILESTONE".equals(Data.str(m, "method"))) throw new PlatformException.Invalid("Only a milestone contract has milestones.");
                List<Map<String, Object>> lines = Data.lines(m);
                Map<String, Object> l = lines.stream().filter(x -> Data.lng(x, "lineNo") == Data.lng(p, "line")).findFirst().orElseThrow(() -> new PlatformException.Invalid("The contract has no line " + Data.lng(p, "line") + "."));
                if (l.get("achievedOn") != null) throw new PlatformException.Invalid("Line " + Data.lng(l, "lineNo") + " is already achieved.");
                l.put("achievedOn", Data.str(p, "on")); l.put("evidence", Data.str(p, "evidence")); l.put("achievedBy", by.username());
                m.put("lines", lines);
            }
            case "transfer" -> {
                if (!"POINT_IN_TIME".equals(Data.str(m, "method"))) throw new PlatformException.Invalid("Only a point-in-time contract has a transfer of control.");
                if (m.get("controlDate") != null) throw new PlatformException.Invalid("Control has already passed on " + m.get("controlDate") + ".");
                m.put("controlDate", Data.str(p, "on")); m.put("controlEvidence", Data.str(p, "evidence")); m.put("controlBy", by.username());
            }
            case "revise" -> {
                String method = Data.str(m, "method");
                List<Object> history = m.get("revisions") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
                if (p.get("estTotalCost") != null) { if (!"COST_TO_COST".equals(method)) throw new PlatformException.Invalid("The estimated cost matters to the cost-to-cost method only."); if (Data.lng(p, "estTotalCost") <= 0) throw new PlatformException.Invalid("The estimate must be greater than zero."); }
                if (p.get("estTotalHours") != null) { if (!"INPUT_HOURS".equals(method)) throw new PlatformException.Invalid("The estimated hours matter to the hours method only."); if (Data.lng(p, "estTotalHours") <= 0) throw new PlatformException.Invalid("The estimate must be greater than zero."); }
                if (p.get("estTotalCost") == null && p.get("estTotalHours") == null) throw new PlatformException.Invalid("Give the new estimate.");
                history.add(Data.mapOf("by", by.username(), "reason", Data.str(p, "reason"), "oldCost", m.get("estTotalCost") == null ? 0L : Data.lng(m, "estTotalCost"), "oldHours", m.get("estTotalHours") == null ? 0L : Data.lng(m, "estTotalHours")));
                if (p.get("estTotalCost") != null) m.put("estTotalCost", Data.lng(p, "estTotalCost"));
                if (p.get("estTotalHours") != null) m.put("estTotalHours", Data.lng(p, "estTotalHours"));
                m.put("revisions", history);
            }
            default -> { return d; }
        }
        return d.withData(m);
    }
}
