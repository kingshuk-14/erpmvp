package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Labour cost of a project from approved timesheets (WP-04, A-604): the hours HCM publishes through {@link LabourHoursApi} (activity = the project number, optionally followed by a slash and a
 * WBS element, for example {@code PJ-000012/1.2}) valued at the cost rate of the employee's grade on the day the work was done ({@link CostRateApi}). Nothing is guessed: an hour without a grade, with
 * no rate on that day, in another currency than the project, or without a leaf WBS element is reported with the reason and never costed at zero.
 * <p>
 * {@link #preview} is read only. {@link #book} (flag {@code ps.labour_cost.enabled}, default off) creates one project cost booking per timesheet line with the cost element LABOUR; it is a management
 * accounting booking in Controlling on the project cost centre exactly like the other project costs. It does NOT post to the general ledger: payroll is not built (A-401) and a ledger entry for the same
 * labour would be counted again when it is; whether and how labour is absorbed into the ledger is approval A-760. Bookings are idempotent on the key timesheet|date|activity.
 */
@Service
public class LabourCostService {
    public static final String COST_ELEMENT = "LABOUR", SOURCE = "LABOUR";
    public static final String BOOKABLE = "BOOKABLE", BOOKED = "BOOKED", NO_GRADE = "NO_GRADE", NO_RATE = "NO_RATE", CURRENCY_MISMATCH = "CURRENCY_MISMATCH", NO_WBS = "NO_WBS", BUDGET_BLOCKED = "BUDGET_BLOCKED";
    private final RecordStores stores;
    private final LabourHoursApi hours;
    private final CostRateApi rates;
    private final ProjectService projects;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final AuditLog audit;

    public LabourCostService(RecordStores stores, LabourHoursApi hours, CostRateApi rates, ProjectService projects, NumberingApi numbering, ConfigApi config, AuditLog audit) {
        this.stores = stores; this.hours = hours; this.rates = rates; this.projects = projects; this.numbering = numbering; this.config = config; this.audit = audit;
    }

    private RecordStore store() { return stores.of("ps"); }

    /** One timesheet line (aggregated per timesheet, day and activity) valued, with the reason when it could not be. */
    public record Line(String key, String timesheet, String employee, String grade, LocalDate date, String activity, String project, String wbs, long hoursMilli, String status, String rate,
                       Long costPerHour, Long billPerHour, String currency, long cost, long billValue) {}

    /** The project number an activity charges: the text before the first slash, trimmed. */
    public static String projectOf(String activity) {
        if (activity == null) return null;
        int i = activity.indexOf('/');
        return (i < 0 ? activity : activity.substring(0, i)).trim();
    }

    public static String wbsOf(String activity) {
        int i = activity.indexOf('/');
        return i < 0 || i == activity.length() - 1 ? null : activity.substring(i + 1).trim();
    }

    private static String keyOf(LabourHoursApi.Entry e) { return e.timesheet() + "|" + e.date() + "|" + e.activity(); }

    /** Values the entries that charge the given project (others are skipped). The set of already booked keys marks lines BOOKED. */
    List<Line> value(Doc project, List<LabourHoursApi.Entry> entries, Set<String> booked) {
        Map<String, LabourHoursApi.Entry> merged = new LinkedHashMap<>();
        for (LabourHoursApi.Entry e : entries) {
            if (!project.number().equals(projectOf(e.activity()))) continue;
            merged.merge(keyOf(e), e, (a, b) -> new LabourHoursApi.Entry(a.employee(), a.date(), a.activity(), a.hoursMilli() + b.hoursMilli(), a.timesheet(), a.grade()));
        }
        List<Map<String, Object>> elements = Data.lines(project.data());
        List<String> leaves = elements.stream().filter(l -> Data.bool(l, "leaf")).map(l -> Data.str(l, "wbs")).toList();
        List<Line> out = new ArrayList<>();
        for (LabourHoursApi.Entry e : merged.values()) {
            String key = keyOf(e), wbs = wbsOf(e.activity());
            if (wbs == null && leaves.size() == 1) wbs = leaves.get(0);
            boolean wbsOk = wbs != null && leaves.contains(wbs);
            String status; String rateCode = null; Long cost = null, bill = null; String cur = project.currency(); long c = 0, b = 0;
            if (e.grade() == null || e.grade().isBlank()) status = NO_GRADE;
            else {
                CostRateApi.Rate r = rates.rate(project.companyCode(), e.grade(), e.date()).orElse(null);
                if (r == null) status = NO_RATE;
                else {
                    rateCode = r.code(); cost = r.costPerHourMinor(); bill = r.billPerHourMinor(); cur = r.currency();
                    c = CostRateApi.value(e.hoursMilli(), r.costPerHourMinor());
                    b = r.billPerHourMinor() == null ? 0 : CostRateApi.value(e.hoursMilli(), r.billPerHourMinor());
                    status = !r.currency().equals(project.currency()) ? CURRENCY_MISMATCH : !wbsOk ? NO_WBS : booked.contains(key) ? BOOKED : BOOKABLE;
                }
            }
            out.add(new Line(key, e.timesheet(), e.employee(), e.grade(), e.date(), e.activity(), project.number(), wbsOk ? wbs : null, e.hoursMilli(), status, rateCode, cost, bill, cur, c, b));
        }
        return out;
    }

    Set<String> bookedKeys(String project) {
        Set<String> keys = new HashSet<>();
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).status("POSTED").limit(200_000))) {
            String k = Data.str(c.data(), "labourKey");
            if (k != null) keys.add(k);
        }
        return keys;
    }

    private Doc project(String number) {
        return store().find(PsDocTypes.PROJECT, number).orElseThrow(() -> new PlatformException.NotFound("Project " + number + " does not exist."));
    }

    /** Read only: every approved hour charged to the project in the period, valued, with what could not be and what is already booked. */
    public Map<String, Object> preview(String project, LocalDate from, LocalDate to) {
        Doc prj = project(project);
        List<Line> lines = value(prj, hours.approvedHours(project, from, to), bookedKeys(project));
        long totalH = 0, unratedH = 0, bookableCost = 0, bookedCost = 0, bookableBill = 0, otherH = 0;
        for (Line l : lines) {
            totalH += l.hoursMilli();
            switch (l.status()) {
                case BOOKABLE -> { bookableCost += l.cost(); bookableBill += l.billValue(); }
                case BOOKED -> bookedCost += l.cost();
                case NO_GRADE, NO_RATE -> unratedH += l.hoursMilli();
                default -> otherH += l.hoursMilli();
            }
        }
        // A-761: hours charged to the project without a WBS element while the project has more than one leaf cannot be allocated: WARN (never block) so the delivery head sees them before the margin report
        long leafCount = Data.lines(prj.data()).stream().filter(w -> Data.bool(w, "leaf")).count(), unallocatedH = 0;
        Set<String> unallocatedSheets = new java.util.TreeSet<>();
        if (leafCount > 1) for (Line l : lines) if (wbsOf(l.activity()) == null) { unallocatedH += l.hoursMilli(); unallocatedSheets.add(l.timesheet()); }
        List<Object> warnings = new ArrayList<>();
        if (unallocatedH > 0) warnings.add("Unallocated hours: " + unallocatedH / 1000.0 + " hour(s) on timesheet(s) " + String.join(", ", unallocatedSheets) + " name project " + project + " without a WBS element, and the project has " + leafCount
                + " leaf elements. Ask the employees to write the activity as " + project + "/<WBS element> (for example " + project + "/1.2). The hours are not booked to any element until then.");
        List<Object> rows = new ArrayList<>();
        for (Line l : lines) rows.add(Data.mapOf("key", l.key(), "timesheet", l.timesheet(), "employee", l.employee(), "grade", l.grade() == null ? "" : l.grade(), "date", l.date().toString(), "activity", l.activity(), "wbs", l.wbs() == null ? "" : l.wbs(),
                "hoursMilli", l.hoursMilli(), "status", l.status(), "rate", l.rate() == null ? "" : l.rate(), "costPerHour", l.costPerHour() == null ? 0L : l.costPerHour(), "currency", l.currency(), "cost", l.cost(), "billValue", l.billValue()));
        return Data.mapOf("project", project, "currency", prj.currency(), "from", from == null ? "" : from.toString(), "to", to == null ? "" : to.toString(), "enabled", config.bool(PsModuleConfig.Keys.LABOUR_COST_ENABLED, null),
                "lines", rows, "totalHoursMilli", totalH, "unallocatedHoursMilli", unallocatedH, "warnings", warnings, "unratedHoursMilli", unratedH, "otherUnbookableHoursMilli", otherH, "bookableCost", bookableCost, "bookedCost", bookedCost, "bookableBillValue", bookableBill,
                "note", "Hours of approved timesheets whose activity is the project number (optionally followed by /WBS element), at the cost rate of the employee's grade on the work date. Unrated hours are listed, never costed at zero. Booking goes to Controlling only; nothing is posted to the general ledger (approval A-760).");
    }

    /** Books every BOOKABLE line of the period as a LABOUR project cost (flag ps.labour_cost.enabled). Lines that would exceed a blocking budget are skipped and reported, never parked as BLOCKED. */
    @Transactional
    public Map<String, Object> book(String project, LocalDate from, LocalDate to, Principal by) {
        if (!config.bool(PsModuleConfig.Keys.LABOUR_COST_ENABLED, null)) throw new PlatformException.Conflict("Booking labour cost is switched off (configuration " + PsModuleConfig.Keys.LABOUR_COST_ENABLED + "). The preview shows what would be booked.");
        Doc prj = project(project);
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, prj.companyCode())) throw new PlatformException.Forbidden("You have no access to company code " + prj.companyCode() + ".");
        List<Line> lines = value(prj, hours.approvedHours(project, from, to), bookedKeys(project));
        List<Object> done = new ArrayList<>(), skipped = new ArrayList<>();
        long total = 0;
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (Line l : lines) {
            if (!BOOKABLE.equals(l.status())) { if (!BOOKED.equals(l.status())) skipped.add(Data.mapOf("key", l.key(), "reason", l.status())); continue; }
            if (l.cost() == 0) { skipped.add(Data.mapOf("key", l.key(), "reason", "ZERO_COST")); continue; }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("project", project); data.put("wbs", l.wbs()); data.put("companyCode", prj.companyCode()); data.put("postingDate", l.date().toString()); data.put("amount", l.cost()); data.put("currency", l.currency());
            data.put("costElement", COST_ELEMENT); data.put("description", "Labour " + l.timesheet() + " " + l.employee() + " grade " + l.grade());
            data.put("source", SOURCE); data.put("labourKey", l.key()); data.put("timesheet", l.timesheet()); data.put("employee", l.employee()); data.put("grade", l.grade()); data.put("rate", l.rate()); data.put("costPerHour", l.costPerHour()); data.put("hoursMilli", l.hoursMilli());
            Doc probe = new Doc(0, PsDocTypes.COST, null, prj.companyCode(), "POSTED", null, l.date(), l.currency(), l.cost(), data, by.username(), now, by.username(), now, 0);
            Doc checked = projects.costBeforeSave(probe, by);
            if (!"POSTED".equals(checked.status())) { skipped.add(Data.mapOf("key", l.key(), "reason", BUDGET_BLOCKED)); continue; }
            String number = numbering.next("PS_" + PsDocTypes.COST, "*", 0);
            Doc saved = store().insert(new Doc(0, PsDocTypes.COST, number, checked.companyCode(), "POSTED", null, checked.docDate(), checked.currency(), checked.amount(), checked.data(), by.username(), now, by.username(), now, 0));
            projects.costPosted(saved, by.username());
            total += l.cost();
            done.add(Data.mapOf("booking", number, "key", l.key(), "amount", l.cost(), "hoursMilli", l.hoursMilli()));
        }
        audit.record(AuditEvent.of(by.username(), "ps", "LABOUR_COST_BOOKED", PsDocTypes.PROJECT, project).withDetail(done.size() + " booking(s), total " + total + " " + prj.currency() + ", " + skipped.size() + " line(s) not booked"));
        return Data.mapOf("project", project, "booked", done, "bookedTotal", total, "skipped", skipped);
    }
}
