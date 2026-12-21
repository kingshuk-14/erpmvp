package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsPermissions;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import com.alphaxine.alphavyne.ps.internal.service.AvailabilityControl;
import com.alphaxine.alphavyne.ps.internal.service.CloseChecks;
import com.alphaxine.alphavyne.ps.internal.service.MilestoneService;
import com.alphaxine.alphavyne.ps.internal.service.ProjectReportService;
import com.alphaxine.alphavyne.ps.internal.service.StructureRules;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A1 endpoints of the Project System: element status, close checks, commitments, milestone trend and the project information reports. Every read goes through the document engine, so company scope and project access apply. */
@RestController
@RequestMapping("/api/ps")
public class PsA1Controller {
    private final DocEngine engine;
    private final StructureRules structure;
    private final CloseChecks closeChecks;
    private final AvailabilityControl avc;
    private final MilestoneService milestones;
    private final ProjectReportService reports;

    public PsA1Controller(DocEngine engine, StructureRules structure, CloseChecks closeChecks, AvailabilityControl avc, MilestoneService milestones, ProjectReportService reports) {
        this.engine = engine; this.structure = structure; this.closeChecks = closeChecks; this.avc = avc; this.milestones = milestones; this.reports = reports;
    }

    private Doc project(String number) { return engine.get("ps", PsDocTypes.PROJECT, number, CurrentUser.require()); }

    private static LocalDate day(String s) {
        try { return s == null || s.isBlank() ? null : LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    private List<Doc> projects(String csv, String company) {
        Principal by = CurrentUser.require();
        if (csv == null || csv.isBlank()) return engine.list("ps", PsDocTypes.PROJECT, RecordStore.Query.of(PsDocTypes.PROJECT).company(company).limit(10000), by);
        List<Doc> out = new ArrayList<>();
        for (String n : csv.split(",")) if (!n.isBlank()) out.add(engine.get("ps", PsDocTypes.PROJECT, n.trim(), by));
        return out;
    }

    @GetMapping("/projects/{number}/wbs-status")
    @RequirePermission(PsPermissions.BUDGET_READ)
    public Map<String, Object> wbsStatus(@PathVariable("number") String number) { return structure.statuses(project(number)); }

    public record StatusRequest(String action, Boolean cascade, String reason) {}

    @PostMapping("/projects/{number}/wbs/{wbs}/status")
    @RequirePermission(PsA1Types.P_WBS_STATUS)
    @Transactional
    public Map<String, Object> setStatus(@PathVariable("number") String number, @PathVariable("wbs") String wbs, @RequestBody StatusRequest body) {
        Principal by = CurrentUser.require();
        project(number);   // scope and project access
        return structure.setStatus(number, wbs, body.action() == null ? "" : body.action(), Boolean.TRUE.equals(body.cascade()), body.reason(), by);
    }

    @GetMapping("/projects/{number}/close-checks")
    @RequirePermission(PsA1Types.P_CLOSE_CHECK)
    public Map<String, Object> closeChecks(@PathVariable("number") String number) { return closeChecks.report(project(number)); }

    @GetMapping("/projects/{number}/commitments")
    @RequirePermission(PsA1Types.P_COMMIT_READ)
    public Map<String, Object> commitments(@PathVariable("number") String number) {
        Doc prj = project(number);
        List<Object> rows = new ArrayList<>();
        Map<String, Long> byWbs = new TreeMap<>();
        long total = 0;
        for (var c : avc.commitmentLines(prj.number())) {
            rows.add(Data.mapOf("po", c.po(), "line", c.line(), "wbs", c.wbs() == null ? "" : c.wbs(), "costElement", c.costElement() == null ? "" : c.costElement(), "expected", c.expected() == null ? "" : c.expected().toString(), "openValue", c.openValue(), "currency", c.currency()));
            byWbs.merge(c.wbs() == null ? "" : c.wbs(), c.openValue(), Long::sum);
            total += c.openValue();
        }
        return Data.mapOf("project", prj.number(), "currency", prj.currency(), "shown", avc.commitmentsOn(), "total", total, "byWbs", byWbs, "rows", rows,
                "note", "Open value of released purchase order lines that name this project as cost object and are not received yet, at the order price net of tax. Purchase requisitions are not commitments in this release.");
    }

    @GetMapping("/projects/{number}/milestone-trend")
    @RequirePermission(PsA1Types.P_MILESTONE_TREND)
    public Map<String, Object> milestoneTrend(@PathVariable("number") String number) { return milestones.trend(project(number).number()); }

    @GetMapping("/reports/line-items")
    @RequirePermission(PsA1Types.P_REPORT_READ)
    public Map<String, Object> lineItems(@RequestParam(name = "projects", required = false) String projects, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "types", required = false) String types,
            @RequestParam(name = "wbs", required = false) String wbs, @RequestParam(name = "costElement", required = false) String costElement, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "groupBy", required = false) String groupBy, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "variant", required = false) String variant, @RequestParam(name = "limit", required = false) Integer limit) {
        Principal by = CurrentUser.require();
        Doc v = reports.variant(variant, by.username(), "LINE_ITEMS");
        ProjectReportService.Filter f = reports.withVariant(ProjectReportService.filter(types, wbs, costElement, day(from), day(to), groupBy, status, limit == null ? 0 : limit), v);
        return reports.lineItems(projects(projects, company), f, v);
    }

    @GetMapping("/reports/cost-elements")
    @RequirePermission(PsA1Types.P_REPORT_READ)
    public Map<String, Object> costElements(@RequestParam(name = "projects", required = false) String projects, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "wbs", required = false) String wbs,
            @RequestParam(name = "costElement", required = false) String costElement, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "period", required = false) String period) {
        ProjectReportService.Filter f = ProjectReportService.filter(null, wbs, costElement, day(from), day(to), null, null, 0);
        if ("none".equals(period)) f = new ProjectReportService.Filter(f.types(), f.wbs(), f.costElement(), f.from(), f.to(), "none", null, 0);
        return reports.costElements(projects(projects, company), f);
    }

    @GetMapping("/projects/{number}/hierarchy")
    @RequirePermission(PsA1Types.P_REPORT_READ)
    public Map<String, Object> hierarchy(@PathVariable("number") String number, @RequestParam(name = "variant", required = false) String variant) {
        Principal by = CurrentUser.require();
        return reports.hierarchy(project(number), reports.variant(variant, by.username(), "HIERARCHY"));
    }

    @GetMapping("/reports/margin")
    @RequirePermission(PsA1Types.P_MARGIN_READ)
    public Map<String, Object> margin(@RequestParam(name = "projects", required = false) String projects, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "groupBy", required = false) String groupBy) {
        return reports.margin(projects(projects, company), groupBy == null || groupBy.isBlank() ? null : groupBy);
    }

    /** The reconciliation run as CSV text (one line per ledger tie, difference and open item). */
    @GetMapping("/reconciliation-runs/{number}/csv")
    @RequirePermission("ps.psrecon.read")
    public Map<String, Object> reconCsv(@PathVariable("number") String number) {
        Doc d = engine.get("ps", PsA1Types.RECON, number, CurrentUser.require());
        StringBuilder sb = new StringBuilder("section,reference,amount\n");
        Map<?, ?> snap = d.data().get("snapshot") instanceof Map<?, ?> m ? m : Map.of();
        sb.append("total,project,").append(Data.str(d.data(), "project")).append('\n');
        for (String k : new String[] {"psTotal", "ledgerTotal", "variance"}) sb.append("total,").append(k).append(',').append(snap.get(k)).append('\n');
        if (snap.get("byElement") instanceof List<?> rows) for (Object o : rows) if (o instanceof Map<?, ?> r) sb.append("cost element,").append(csv(String.valueOf(r.get("costElement")))).append(',').append(r.get("variance")).append('\n');
        for (String k : new String[] {"unpostedInFiItems", "unpostedInCoItems"}) if (snap.get(k) instanceof List<?> rows) for (Object o : rows) if (o instanceof Map<?, ?> r) sb.append(k.startsWith("unpostedInFi") ? "not in ledger," : "not in controlling,").append(csv(String.valueOf(r.get("booking") != null ? r.get("booking") : r.get("goodsIssue")))).append(',').append(r.get("amount")).append('\n');
        sb.append("note,explanation,").append(csv(Data.str(d.data(), "note") == null ? "" : Data.str(d.data(), "note"))).append('\n');
        return Data.mapOf("name", number + ".csv", "content", sb.toString(), "status", d.status());
    }

    private static String csv(String s) { return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s; }
}
