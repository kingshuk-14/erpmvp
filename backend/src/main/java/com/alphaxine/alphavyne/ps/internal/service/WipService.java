package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Unbilled revenue and work in progress at a period end (WP-07, CR-02, A-402). READ ONLY: nothing here posts to the general ledger, creates a document or changes a record; the CA posts the
 * journal from the exported template. Ind AS 115 revenue recognition is not built.
 * <p>
 * Work done on a project, up to the period end, is the sum of (a) approved timesheet hours valued at the bill rate of the employee's grade on the work date ({@link LabourCostService#value}, the
 * same grade rates as WP-04) and (b) posted project costs other than booked labour (the same hours would be counted twice) at cost, that is passed on without mark-up (approval A-763). The system has no
 * link between an hour or a cost and a billing document (billing is by milestone, PS-003), so what is billed is applied by value, oldest work first (A-763): billed revenue is the gross value of each
 * posted stage or variation invoice (net + advance recovered + retention withheld); the advance (a liability, not revenue) and the retention release (already inside the stage gross) are not counted.
 * Whatever work is left after that is unbilled. Billing ahead of the work is never netted against other projects or periods: it is shown as billed in excess.
 * <p>
 * Reconciliation per project: billed before the period + billed in the period + unbilled at the period end = contract-to-date revenue recognised if the template is posted; the variance line is the
 * value of work done minus that figure (it is negative only by the excess billing). An independent control compares the posted project invoices in Sales with the invoices the billing plan
 * recorded; any difference is shown, not hidden. Hours without a grade, without a rate on the work day, or in another currency than the project are listed and excluded, never valued at zero;
 * hours of a grade without a bill rate are listed as unpriced, their cost is in the cost column but they add nothing to unbilled revenue.
 */
@Service
public class WipService {
    public static final String BANNER = "NOT POSTED. This report and the journal template are information for the CA. Nothing was posted to the general ledger and nothing will be: review the figures, adjust, and post the journal yourself in Finance.";
    /** A-763 (CA, 2026-12-08): the report and the journal footer must say so. */
    public static final String APPROXIMATION = "Billing is applied by value to the oldest work first. This is an approximation: the system has no link from hours or costs to billing documents.";
    private static final Set<String> REVENUE_KINDS_EXCLUDED = Set.of("ADVANCE", "RETENTION");
    private final RecordStores stores;
    private final LabourHoursApi hours;
    private final LabourCostService labour;
    private final ProjectBillingApi billing;
    private final ConfigApi config;

    private ProjectAccess access;

    public WipService(RecordStores stores, LabourHoursApi hours, LabourCostService labour, ProjectBillingApi billing, ConfigApi config) {
        this.stores = stores; this.hours = hours; this.labour = labour; this.billing = billing; this.config = config;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public WipService(RecordStores stores, LabourHoursApi hours, LabourCostService labour, ProjectBillingApi billing, ConfigApi config, ProjectAccess access) {
        this(stores, hours, labour, billing, config);
        this.access = access;
    }

    /** Wires the project access rule (tests; Spring uses the constructor). */
    public void restrictBy(ProjectAccess access) { this.access = access; }

    private RecordStore store() { return stores.of("ps"); }

    private static final class Bucket { long hoursMilli, labourCost, labourBill, otherCost; long work() { return labourBill + otherCost; } }

    /** One project's WIP: month rows, reconciliation, warnings. Package visible for the journal. */
    Map<String, Object> project(Doc prj, LocalDate from, LocalDate to) {
        String number = prj.number(), cur = prj.currency();
        TreeMap<YearMonth, Bucket> months = new TreeMap<>();
        List<String> warnings = new ArrayList<>();
        long unratedMilli = 0, unpricedMilli = 0, mismatchMilli = 0, excludedCosts = 0;
        for (LabourCostService.Line l : labour.value(prj, hours.approvedHours(number, null, to), Set.of())) {
            switch (l.status()) {
                case LabourCostService.NO_GRADE, LabourCostService.NO_RATE -> { unratedMilli += l.hoursMilli(); continue; }
                case LabourCostService.CURRENCY_MISMATCH -> { mismatchMilli += l.hoursMilli(); continue; }
                default -> { }
            }
            Bucket b = months.computeIfAbsent(YearMonth.from(l.date()), k -> new Bucket());
            b.hoursMilli += l.hoursMilli(); b.labourCost += l.cost();
            if (l.billPerHour() == null) unpricedMilli += l.hoursMilli(); else b.labourBill += l.billValue();
        }
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", number).status("POSTED").limit(200_000))) {
            if (LabourCostService.SOURCE.equals(Data.str(c.data(), "source")) || c.docDate() == null || c.docDate().isAfter(to)) continue;
            if (!cur.equals(c.currency())) { excludedCosts += c.amount(); continue; }
            months.computeIfAbsent(YearMonth.from(c.docDate()), k -> new Bucket()).otherCost += c.amount();
        }
        // billed revenue per posted invoice: the plan holds the gross, Sales holds the billing date
        Map<String, Long> grossOf = new HashMap<>(); long planNet = 0;
        for (Doc plan : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", number).limit(100)))
            if (plan.data().get("invoices") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m && "POSTED".equals(m.get("status"))) {
                Object g = m.get("gross"), n = m.get("net");
                if (n instanceof Number nn) planNet += nn.longValue();
                grossOf.put(String.valueOf(m.get("number")), g instanceof Number gn ? gn.longValue() : n instanceof Number nn2 ? nn2.longValue() : 0L);
            }
        long before = 0, inPeriod = 0, docNet = 0;
        for (ProjectBillingApi.Posted p : billing.posted(number)) {
            docNet += p.net();
            if (REVENUE_KINDS_EXCLUDED.contains(p.kind()) || p.date().isAfter(to)) continue;
            long gross = grossOf.getOrDefault(p.number(), p.net());
            if (p.date().isBefore(from)) before += gross; else inPeriod += gross;
        }
        long billedToDate = before + inPeriod, remaining = billedToDate, work = 0, unbilled = 0, cost = 0;
        List<Object> rows = new ArrayList<>();
        for (Map.Entry<YearMonth, Bucket> e : months.entrySet()) {
            Bucket b = e.getValue();
            long applied = Math.min(b.work(), remaining); remaining -= applied;
            long open = b.work() - applied;
            work += b.work(); unbilled += open; cost += b.labourCost + b.otherCost;
            boolean in = !e.getKey().isBefore(YearMonth.from(from)) && !e.getKey().isAfter(YearMonth.from(to));
            rows.add(Data.mapOf("month", e.getKey().toString(), "inPeriod", in, "hoursMilli", b.hoursMilli, "labourCost", b.labourCost, "labourBillValue", b.labourBill, "otherCost", b.otherCost,
                    "costValue", b.labourCost + b.otherCost, "workValue", b.work(), "billedApplied", applied, "unbilled", open));
        }
        long variance = work - (billedToDate + unbilled), control = docNet - planNet;
        if (unratedMilli > 0) warnings.add(unratedMilli + " thousandths of an hour have no grade or no cost rate on the work day and are NOT in these figures (set the grade and enter the rate).");
        if (unpricedMilli > 0) warnings.add(unpricedMilli + " thousandths of an hour are of a grade without a bill rate: their cost is shown, they add nothing to unbilled revenue.");
        if (mismatchMilli > 0) warnings.add(mismatchMilli + " thousandths of an hour have a rate in another currency than the project and are NOT in these figures.");
        if (excludedCosts != 0) warnings.add("Project costs of " + excludedCosts + " in another currency than the project are NOT in these figures.");
        if (remaining > 0) warnings.add("Billed in excess of the work done by " + remaining + " " + cur + ": not netted against anything else; the reconciliation variance shows it.");
        if (control != 0) warnings.add("Project invoices in Sales differ from the invoices the billing plan recorded by " + control + " " + cur + "; find the difference before posting the journal.");
        Map<String, Object> rec = Data.mapOf("workValueToDate", work, "billedBeforePeriod", before, "billedInPeriod", inPeriod, "billedToDate", billedToDate, "unbilledAtPeriodEnd", unbilled,
                "revenueRecognisedToDate", billedToDate + unbilled, "variance", variance, "billedInExcess", remaining, "billingControlVariance", control);
        return Data.mapOf("project", number, "name", Data.str(prj.data(), "name") == null ? "" : Data.str(prj.data(), "name"), "currency", cur, "rows", rows, "costValueToDate", cost, "unratedHoursMilli", unratedMilli, "unpricedHoursMilli", unpricedMilli,
                "currencyMismatchHoursMilli", mismatchMilli, "reconciliation", rec, "warnings", warnings);
    }

    /** The report for a company, all its projects (or one), for the period from..to. Billing and work are taken up to the period end. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> report(String company, LocalDate from, LocalDate to, String project, Principal by) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (from == null || to == null) throw new PlatformException.Invalid("Give the period: from and to, for example 2026-11-01 and 2026-11-30.");
        if (from.isAfter(to)) throw new PlatformException.Invalid("The period starts after it ends.");
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        List<Object> projects = new ArrayList<>();
        Map<String, long[]> totals = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        for (Doc prj : store().list(RecordStore.Query.of(PsDocTypes.PROJECT).company(company).limit(50_000))) {
            if ("CANCELLED".equals(prj.status()) || (project != null && !project.isBlank() && !project.equals(prj.number()))) continue;
            if (access != null && !access.visible(prj, by)) continue;   // PS-053: a project the person may not see is not in their report (with ps.access.by_project off every project is visible)
            Map<String, Object> p = project(prj, from, to);
            projects.add(p);
            Map<String, Object> r = (Map<String, Object>) p.get("reconciliation");
            long[] t = totals.computeIfAbsent(prj.currency(), k -> new long[7]);
            t[0] += Data.lng(r, "workValueToDate"); t[1] += Data.lng(r, "billedBeforePeriod"); t[2] += Data.lng(r, "billedInPeriod"); t[3] += Data.lng(r, "unbilledAtPeriodEnd");
            t[4] += Data.lng(r, "revenueRecognisedToDate"); t[5] += Data.lng(r, "variance"); t[6] += Data.lng(r, "billingControlVariance");
            for (String w : (List<String>) p.get("warnings")) warnings.add(prj.number() + ": " + w);
        }
        if (project != null && !project.isBlank() && projects.isEmpty()) throw new PlatformException.NotFound("Project " + project + " does not exist in company " + company + ".");
        List<Object> byCurrency = new ArrayList<>();
        for (Map.Entry<String, long[]> e : totals.entrySet()) {
            long[] t = e.getValue();
            byCurrency.add(Data.mapOf("currency", e.getKey(), "workValueToDate", t[0], "billedBeforePeriod", t[1], "billedInPeriod", t[2], "unbilledAtPeriodEnd", t[3], "revenueRecognisedToDate", t[4], "variance", t[5], "billingControlVariance", t[6]));
        }
        return Data.mapOf("banner", BANNER, "posts", false, "company", company, "from", from.toString(), "to", to.toString(), "projects", projects, "totals", byCurrency, "warnings", warnings,
                "accountKeys", Data.mapOf("unbilledRevenue", config.string(PsModuleConfig.Keys.WIP_UNBILLED_KEY, null), "projectRevenue", config.string(PsModuleConfig.Keys.WIP_REVENUE_KEY, null)),
                "note", "Work done = approved hours at the bill rate of the grade on the work date + posted project costs at cost (no mark-up). Billed revenue = stage and variation invoices at gross (advance and retention release excluded). " + APPROXIMATION);
    }

    private static String q(String s) {
        if (s == null) return "";
        String t = s;
        if (!t.isEmpty() && "=+-@\t\r".indexOf(t.charAt(0)) >= 0) t = "'" + t;
        return t.contains(",") || t.contains("\"") || t.contains("\n") ? "\"" + t.replace("\"", "\"\"") + "\"" : t;
    }

    /**
     * The journal template (CSV): per project with unbilled revenue in the currency, Dr unbilled revenue and Cr project revenue, with the account KEYS from configuration (or the request) and not
     * account numbers: the CA maps them. Amounts are in minor units of the currency. Ends with the totals and a blank sign-off block. Never posted.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> journal(String company, LocalDate from, LocalDate to, String project, String currency, String unbilledKey, String revenueKey, Principal by) {
        Map<String, Object> rep = report(company, from, to, project, by);
        List<Map<String, Object>> totals = (List<Map<String, Object>>) rep.get("totals");
        String cur = currency;
        if (cur == null || cur.isBlank()) {
            if (totals.size() > 1) throw new PlatformException.Invalid("Projects are in more than one currency; give the currency of the journal (one journal per currency).");
            cur = totals.isEmpty() ? "" : String.valueOf(totals.get(0).get("currency"));
        }
        String dr = unbilledKey == null || unbilledKey.isBlank() ? config.string(PsModuleConfig.Keys.WIP_UNBILLED_KEY, null) : unbilledKey.trim();
        String cr = revenueKey == null || revenueKey.isBlank() ? config.string(PsModuleConfig.Keys.WIP_REVENUE_KEY, null) : revenueKey.trim();
        StringBuilder sb = new StringBuilder();
        sb.append("Journal template - NOT POSTED,").append(q(BANNER)).append('\n');
        sb.append("Company,").append(q(company)).append('\n').append("Period,").append(from).append(',').append(to).append('\n').append("Currency,").append(q(cur)).append('\n');
        sb.append("Amounts,minor units of the currency (for example paise)\n\n");
        sb.append("Line,Account key,Debit or credit,Project,Debit,Credit,Text,Reversal\n");
        // A-763: each month reverses the prior month's journal, otherwise the balance compounds. The reversal lines (flag Y) swap the sides of the prior month-end unbilled revenue and are dated the first day of this period.
        LocalDate priorTo = from.minusDays(1), priorFrom = from.minusMonths(1);
        Map<String, Object> priorRep = report(company, priorFrom, priorTo, project, by);
        long reversal = 0; int rline = 0;
        for (Map<String, Object> p : (List<Map<String, Object>>) (List<?>) priorRep.get("projects")) {
            if (!cur.equals(p.get("currency"))) continue;
            long u = Data.lng((Map<String, Object>) p.get("reconciliation"), "unbilledAtPeriodEnd");
            if (u <= 0) continue;
            String text = "Reversal of the unbilled revenue journal of " + priorTo + " " + p.get("project") + " (post dated " + from + ")";
            sb.append('R').append(++rline).append(',').append(q(cr)).append(",Dr,").append(q(String.valueOf(p.get("project")))).append(',').append(u).append(",,").append(q(text)).append(",Y\n");
            sb.append('R').append(++rline).append(',').append(q(dr)).append(",Cr,").append(q(String.valueOf(p.get("project")))).append(",,").append(u).append(',').append(q(text)).append(",Y\n");
            reversal += u;
        }
        sb.append("Reversal total (prior month),,,,").append(reversal).append(',').append(reversal).append(",,Y\n");
        long total = 0; int line = 0, projectsIncluded = 0;
        for (Map<String, Object> p : (List<Map<String, Object>>) (List<?>) rep.get("projects")) {
            if (!cur.equals(p.get("currency"))) continue;
            long u = Data.lng((Map<String, Object>) p.get("reconciliation"), "unbilledAtPeriodEnd");
            if (u <= 0) continue;
            String text = "Unbilled revenue at " + to + " " + p.get("project");
            sb.append(++line).append(',').append(q(dr)).append(",Dr,").append(q(String.valueOf(p.get("project")))).append(',').append(u).append(",,").append(q(text)).append(",N\n");
            sb.append(++line).append(',').append(q(cr)).append(",Cr,").append(q(String.valueOf(p.get("project")))).append(",,").append(u).append(',').append(q(text)).append(",N\n");
            total += u; projectsIncluded++;
        }
        sb.append("Total,,,,").append(total).append(',').append(total).append(",,N\n\n");
        sb.append("Basis,").append(q(APPROXIMATION)).append('\n');
        sb.append("Sign-off (to be completed by hand; the system does not post this journal)\n");
        sb.append("Prepared from report,Unbilled revenue and WIP ").append(from).append(" to ").append(to).append('\n');
        sb.append("Reviewed by (CA),\nMembership number,\nSignature,\nDate,\nFinance journal number when posted,\nReversal planned for,").append(to.plusDays(1)).append(" (this journal is reversed by the next month's template)\n");
        return Data.mapOf("filename", "wip-journal-" + company + "-" + to + ".csv", "mediaType", "text/csv", "content", sb.toString(), "total", total, "reversalTotal", reversal, "reversalOf", priorTo.toString(), "basis", APPROXIMATION, "currency", cur, "projects", projectsIncluded, "posts", false, "banner", BANNER);
    }
}
