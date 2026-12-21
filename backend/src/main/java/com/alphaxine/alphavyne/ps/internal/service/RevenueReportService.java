package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.sd.api.RevenueBookedApi;
import com.alphaxine.alphavyne.sd.api.ServiceBillingApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Reconciliation reports of wave A2 (A-1301). Read only: they report differences and correct nothing. */
@Service
public class RevenueReportService {
    private final RecordStores stores;
    private final LabourHoursApi hours;
    private final BillingRunService runs;
    private final ServiceBillingApi billing;
    private final ResultsAnalysisService analysis;
    private final RevenueBookedApi booked;

    public RevenueReportService(RecordStores stores, LabourHoursApi hours, BillingRunService runs, ServiceBillingApi billing, ResultsAnalysisService analysis, RevenueBookedApi booked) {
        this.stores = stores; this.hours = hours; this.runs = runs; this.billing = billing; this.analysis = analysis; this.booked = booked;
    }

    /** Billing reconciliation per project with an active plan: approved hours in the period, hours already billed (claimed), hours still unbilled and why, invoices by status, what a run would bill now. */
    public Map<String, Object> billing(String company, LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give the period: from and to (to not before from).");
        BillingRunService.Result preview = runs.compute(company, from, to, null, by);
        Set<String> claimed = billing.claimedKeys("TM:");
        List<Object> rows = new ArrayList<>();
        Map<String, Long> totals = new TreeMap<>();
        for (Doc plan : stores.of("ps").list(RecordStore.Query.of(PsRevenue.SVCPLAN).company(company).status("ACTIVE").limit(50_000))) {
            String prj = Data.str(plan.data(), "project");
            long approved = 0, billed = 0;
            if ("TM".equals(Data.str(plan.data(), "mode"))) for (LabourHoursApi.Entry e : hours.approvedHours(prj, from, to)) {
                if (!prj.equals(LabourCostService.projectOf(e.activity()))) continue;
                approved += e.hoursMilli();
                if (claimed.contains("TM:" + e.timesheet() + "|" + e.date() + "|" + e.activity())) billed += e.hoursMilli();
            }
            Map<String, Long> byStatus = new TreeMap<>();
            for (Doc i : stores.of("sd").list(RecordStore.Query.of("SVCINV").company(company).data("runRef", plan.number()).limit(100_000))) byStatus.merge(i.status(), Data.lng(i.data(), "net"), Long::sum);
            Map<String, Long> reasons = new TreeMap<>(); long wouldBill = 0;
            for (Map<String, Object> s : preview.skipped()) if (plan.number().equals(s.get("plan"))) reasons.merge(String.valueOf(s.get("reason")), Data.lng(s, "hoursMilli"), Long::sum);
            for (var d : preview.drafts()) if (plan.number().equals(d.runRef())) wouldBill += d.lines().stream().mapToLong(ServiceBillingApi.Line::net).sum();
            rows.add(Data.mapOf("plan", plan.number(), "project", prj, "mode", Data.str(plan.data(), "mode"), "currency", plan.currency(), "approvedHoursMilli", approved, "billedHoursMilli", billed, "unbilledHoursMilli", approved - billed,
                    "unbilledByReasonHoursMilli", reasons, "invoicedByStatusNet", byStatus, "billableNowNet", wouldBill));
            totals.merge("approvedHoursMilli", approved, Long::sum); totals.merge("billedHoursMilli", billed, Long::sum);
        }
        return Data.mapOf("company", company, "from", from.toString(), "to", to.toString(), "rows", rows, "totals", totals, "posts", false,
                "note", "Unbilled hours = approved hours minus hours whose source is on a draft or invoice. The reasons say why unbilled hours are not billable yet (no billable flag, no rate, ambiguous rate, other currency, over the cap). Nothing is corrected here.");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Map<String, Object>> byContract(Map<String, Object> a) {
        Map<String, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) (List<?>) a.get("rows")) m.put(Data.str(r, "contract"), r);
        return m;
    }

    /** Roll-forward per contract between two period ends, with the control against the posted run of the closing date. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> rollForward(String company, LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give the period: from and to (to not before from).");
        Map<String, Object> open = analysis.analyse(company, from.minusDays(1), by), close = analysis.analyse(company, to, by);
        Map<String, Map<String, Object>> o = byContract(open), c = byContract(close);
        List<Object> rows = new ArrayList<>();
        long breaks = 0;
        for (var e : c.entrySet()) {
            Map<String, Object> cr = e.getValue(), or = o.get(e.getKey());
            long recOpen = or == null ? 0 : Data.lng(or, "recognisedToDate"), billOpen = or == null ? 0 : Data.lng(or, "billedToDate");
            long rec = Data.lng(cr, "recognisedToDate") - recOpen, bil = Data.lng(cr, "billedToDate") - billOpen;
            long diffOpen = recOpen - billOpen, diffClose = Data.lng(cr, "difference");
            boolean ok = diffOpen + rec - bil == diffClose;
            if (!ok) breaks++;
            rows.add(Data.mapOf("contract", e.getKey(), "currency", Data.str(cr, "currency"), "method", Data.str(cr, "method"), "openingDifference", diffOpen, "revenueRecognisedInPeriod", rec, "revenueBilledInPeriod", bil, "closingDifference", diffClose, "closingAsset", Data.lng(cr, "contractAsset"), "closingLiability", Data.lng(cr, "contractLiability"), "identityHolds", ok));
        }
        long postedAsset = 0, postedLiab = 0; String runNo = null;
        for (Doc r : stores.of("ps").list(RecordStore.Query.of(PsRevenue.RARUN).company(company).status(PsRevenue.RA_POSTED).limit(1000)))
            if (to.toString().equals(Data.str(r.data(), "periodEnd"))) {
                runNo = r.number();
                for (Map<String, Object> p : (List<Map<String, Object>>) (List<?>) (r.data().get("postings") instanceof List<?> l ? l : List.of())) {
                    String k = Data.str(p, "kind");
                    if ("A".equals(k)) postedAsset += Data.lng(p, "amount"); else if ("L".equals(k)) postedLiab += Data.lng(p, "amount");
                }
            }
        Map<String, Object> t = (Map<String, Object>) close.get("totals");
        return Data.mapOf("company", company, "from", from.toString(), "to", to.toString(), "rows", rows, "identityBreaks", breaks, "postedRun", runNo == null ? "" : runNo, "postedAsset", postedAsset, "postedLiability", postedLiab,
                "computedAsset", Data.lng(t, "contractAsset"), "computedLiability", Data.lng(t, "contractLiability"), "assetDifference", Data.lng(t, "contractAsset") - postedAsset, "liabilityDifference", Data.lng(t, "contractLiability") - postedLiab,
                "unattributed", close.get("unattributed"), "posts", false,
                "note", "Closing difference = opening difference + revenue recognised - revenue billed. The posted run of the closing date is compared with the computed asset and liability (rows in different currencies are added as given: use one currency per company for this control). Differences are reported, never adjusted.");
    }
}
