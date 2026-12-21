package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import com.alphaxine.alphavyne.sd.api.ServiceBillingApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Billing run (A-1301): turns what may be billed into DRAFT service invoices in Sales. Time and material: approved timesheet hours flagged billable (the flag of the timesheet line; a line with no flag is
 * billable only when ps.billing.billable_from_util_rules is on and a utilisation rule classes its activity as billable), priced from the rate card (never at zero: no rate, an ambiguous rate or a rate in
 * another currency leaves the hour unbilled and listed). Milestone and periodic plans: achieved milestones and dated lines. Every billed source has a key claimed in Sales, so nothing is billed twice;
 * a not-to-exceed amount stops the plan before it is passed. {@link #compute} writes nothing; {@link #execute} creates the drafts. Tax is entered on the draft by the biller (A-17).
 */
@Service
public class BillingRunService {
    private final RecordStores stores;
    private final LabourHoursApi hours;
    private final RateCardService rates;
    private final CostRateApi costRates;
    private final ServiceBillingApi billing;
    private final ConfigApi config;

    public BillingRunService(RecordStores stores, LabourHoursApi hours, RateCardService rates, CostRateApi costRates, ServiceBillingApi billing, ConfigApi config) {
        this.stores = stores; this.hours = hours; this.rates = rates; this.costRates = costRates; this.billing = billing; this.config = config;
    }

    private RecordStore store() { return stores.of("ps"); }

    /** What a run would create: drafts per plan and the reasons why other work was not billed. */
    public record Result(List<ServiceBillingApi.Draft> drafts, List<Map<String, Object>> skipped, Map<String, Object> totals) {}

    private static String keyOf(LabourHoursApi.Entry e) { return "TM:" + e.timesheet() + "|" + e.date() + "|" + e.activity(); }

    private boolean billable(LabourHoursApi.Entry e, List<Doc> utilRules, boolean fromRules) {
        if (e.billable() != null) return e.billable();
        if (!fromRules || e.activity() == null) return false;
        Doc best = null;
        for (Doc r : utilRules) if (e.activity().startsWith(Data.str(r.data(), "activityPrefix")) && (best == null || Data.str(r.data(), "activityPrefix").length() > Data.str(best.data(), "activityPrefix").length())) best = r;
        return best != null && "BILLABLE".equals(Data.str(best.data(), "utilClass"));
    }

    private long billedNet(String plan) {
        long sum = 0;
        for (Doc i : stores.of("sd").list(RecordStore.Query.of(SdRevenue.SVCINV).data("runRef", plan).limit(100_000))) if (!"CANCELLED".equals(i.status())) sum += Data.lng(i.data(), "net");
        return sum;
    }

    public Result compute(String company, LocalDate from, LocalDate to, String project, Principal by) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give the period: from and to (to not before from).");
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        Set<String> claimed = billing.claimedKeys(null);
        List<Doc> utilRules = store().list(RecordStore.Query.of("ref.UTIL_CATEGORY").status("ACTIVE").limit(1000));
        boolean fromRules = config.bool(PsRevenue.CFG_BILLABLE_FROM_RULES, company), fallback = config.bool(PsRevenue.CFG_FALLBACK_GRADE_RATE, company);
        List<ServiceBillingApi.Draft> drafts = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        long hoursBilled = 0, net = 0; int lineCount = 0;
        for (Doc plan : store().list(RecordStore.Query.of(PsRevenue.SVCPLAN).company(company).status("ACTIVE").limit(50_000))) {
            Map<String, Object> pd = plan.data();
            String prj = Data.str(pd, "project");
            if (project != null && !project.isBlank() && !project.equals(prj)) continue;
            if (Data.str(pd, "validTo") != null && LocalDate.parse(Data.str(pd, "validTo")).isBefore(from)) continue;
            LocalDate planFrom = LocalDate.parse(Data.str(pd, "validFrom"));
            LocalDate f = planFrom.isAfter(from) ? planFrom : from, t = Data.str(pd, "validTo") != null && LocalDate.parse(Data.str(pd, "validTo")).isBefore(to) ? LocalDate.parse(Data.str(pd, "validTo")) : to;
            String cur = plan.currency(), customer = Data.str(pd, "customer"), mode = Data.str(pd, "mode");
            List<ServiceBillingApi.Line> lines = new ArrayList<>();
            if ("TM".equals(mode)) {
                Map<String, LabourHoursApi.Entry> merged = new LinkedHashMap<>();
                for (LabourHoursApi.Entry e : hours.approvedHours(prj, f, t)) {
                    if (!prj.equals(LabourCostService.projectOf(e.activity()))) continue;
                    merged.merge(keyOf(e), e, (a, b) -> new LabourHoursApi.Entry(a.employee(), a.date(), a.activity(), a.hoursMilli() + b.hoursMilli(), a.timesheet(), a.grade(), a.billable()));
                }
                long cap = pd.get("capNet") == null ? 0 : Data.lng(pd, "capNet"), running = cap > 0 ? billedNet(plan.number()) : 0;
                boolean capHit = false;
                for (LabourHoursApi.Entry e : merged.values()) {
                    String key = keyOf(e);
                    if (claimed.contains(key)) continue;   // already on a draft or an invoice: not an exception, simply not new
                    if (!billable(e, utilRules, fromRules)) { skipped.add(skip(plan, key, e, e.billable() == null ? "NO_BILLABLE_FLAG" : "NON_BILLABLE", 0)); continue; }
                    RateCardService.Resolved r = rates.resolve(e.employee(), e.grade(), customer, prj, cur, e.date());
                    Long rate = r.ratePerHour();
                    String status = r.status().name();
                    if (rate == null && fallback && e.grade() != null && !e.grade().isBlank()) {
                        var cr = costRates.rate(company, e.grade(), e.date());
                        if (cr.isPresent() && cr.get().billPerHourMinor() != null && cr.get().currency().equals(cur) && r.status() != RateCardService.Status.AMBIGUOUS) { rate = cr.get().billPerHourMinor(); status = "OK"; }
                    }
                    if (rate == null) { skipped.add(skip(plan, key, e, status, 0)); continue; }
                    long amount = CostRateApi.value(e.hoursMilli(), rate);
                    if (amount <= 0) { skipped.add(skip(plan, key, e, "ZERO_AMOUNT", 0)); continue; }
                    if (cap > 0 && (capHit || running + amount > cap)) { capHit = true; skipped.add(skip(plan, key, e, "OVER_CAP", amount)); continue; }
                    running += amount;
                    String wbs = LabourCostService.wbsOf(e.activity());
                    lines.add(new ServiceBillingApi.Line("Consultant " + e.employee() + (e.grade() == null ? "" : " (" + e.grade() + ")") + " " + e.date() + " " + e.activity() + " [" + e.timesheet() + "] " + Qty.text(e.hoursMilli()) + " h",
                            e.hoursMilli(), rate, amount, 0, key, wbs));
                    hoursBilled += e.hoursMilli();
                }
            } else {
                int no = 0;
                for (Map<String, Object> l : Data.lines(pd)) {
                    no++;
                    String key = "PLAN:" + plan.number() + ":" + no;
                    if (claimed.contains(key)) continue;
                    LocalDate due = Data.str(l, "dueDate") == null ? null : LocalDate.parse(Data.str(l, "dueDate"));
                    boolean ready = "MILESTONE".equals(mode) ? Boolean.TRUE.equals(l.get("achieved")) && LocalDate.parse(Data.str(l, "achievedOn")).compareTo(t) <= 0 : due != null && !due.isAfter(t);
                    if (!ready) continue;
                    lines.add(new ServiceBillingApi.Line(Data.str(l, "name") + " (" + plan.number() + ")", 0, 0, Data.lng(l, "amount"), 0, key, Data.str(l, "wbs")));
                }
            }
            if (lines.isEmpty()) continue;
            lines.forEach(l -> {});
            drafts.add(new ServiceBillingApi.Draft(company, customer, to, cur, prj, Data.str(pd, "revenueContract"), "TM".equals(mode) ? "TM_RUN" : "PLAN", plan.number(), plan.number() + " " + f + ".." + t, f, t, lines));
            for (var l : lines) { net += l.net(); lineCount++; }
        }
        Map<String, Object> totals = Data.mapOf("drafts", (long) drafts.size(), "lines", (long) lineCount, "net", net, "hoursMilli", hoursBilled, "skipped", (long) skipped.size());
        return new Result(drafts, skipped, totals);
    }

    private static Map<String, Object> skip(Doc plan, String key, LabourHoursApi.Entry e, String reason, long amount) {
        return Data.mapOf("plan", plan.number(), "key", key, "employee", e.employee(), "date", e.date().toString(), "activity", e.activity(), "hoursMilli", e.hoursMilli(), "reason", reason, "amount", amount);
    }

    /** Creates the drafts (the caller's transaction; each draft claims its sources). Returns the result with the draft numbers. */
    public Map<String, Object> execute(String company, LocalDate runDate, LocalDate from, LocalDate to, String project, Principal by) {
        Result r = compute(company, from, to, project, by);
        List<Object> created = new ArrayList<>();
        for (ServiceBillingApi.Draft d : r.drafts()) {
            ServiceBillingApi.Draft dd = new ServiceBillingApi.Draft(d.companyCode(), d.customer(), runDate, d.currency(), d.project(), d.revenueContract(), d.source(), d.runRef(), d.reference(), d.periodFrom(), d.periodTo(), d.lines());
            String number = billing.createDraft(dd, by);
            created.add(Data.mapOf("invoice", number, "plan", d.runRef(), "project", d.project(), "lines", (long) d.lines().size(), "net", d.lines().stream().mapToLong(ServiceBillingApi.Line::net).sum()));
        }
        return Data.mapOf("drafts", created, "skipped", r.skipped(), "totals", r.totals());
    }

    public Map<String, Object> preview(String company, LocalDate from, LocalDate to, String project, Principal by) {
        Result r = compute(company, from, to, project, by);
        List<Object> rows = new ArrayList<>();
        for (var d : r.drafts()) rows.add(Data.mapOf("plan", d.runRef(), "project", d.project(), "customer", d.customer(), "currency", d.currency(), "lines", (long) d.lines().size(), "net", d.lines().stream().mapToLong(ServiceBillingApi.Line::net).sum()));
        return Data.mapOf("posts", false, "drafts", rows, "skipped", r.skipped(), "totals", r.totals(), "note", "Preview: nothing was created. Hours without a billable flag, without a rate, with an ambiguous rate or in another currency are listed and not billed; hours already on a draft or an invoice are not shown.");
    }
}
