package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.fi.api.FiRevenue;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.sd.api.RevenueBookedApi;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Results analysis and Ind AS 115 recognition postings (A-1301). NEEDS THE CA'S SIGNED METHOD (approval A-1301, A-1330): posting is refused unless fi.revenue.recognition.enabled is on, and that switch cannot be
 * turned on before fi.revenue.method_signed, the signer and the date are recorded. {@link #analyse} is read only and always available, so the accountant can review the figures before signing.
 * <p>
 * Per revenue contract (performance obligation) the revenue recognised to the period end follows its method: POINT_IN_TIME (all of the price from the date control passed), COST_TO_COST (price times cost to date over
 * estimated total cost), INPUT_HOURS (the same on hours), MILESTONE (the weights of achieved milestones), RATABLE (days elapsed over days of performance). Progress is capped at 100 % and never negative; a
 * change of estimate is a cumulative catch-up because every run recomputes from the start. Billing credits revenue at the invoice (Sales); the run posts only the DIFFERENCE between revenue recognised and revenue
 * billed, to date: recognised above billed = contract asset (unbilled revenue), billed above recognised = contract liability (deferred revenue for a ratable contract). The postings are dated the period end and
 * are reversed on the first day of the next run's period, so at every period end the balance equals recognised minus billed to date. With contract WIP on, the cost of a point-in-time contract whose control has not
 * passed is held as contract WIP the same way. Integer minor units, rounded half up.
 */
@Service
public class ResultsAnalysisService {
    private final RecordStores stores;
    private final LabourHoursApi hours;
    private final RevenueBookedApi booked;
    private final PostingApi posting;
    private final ConfigApi config;

    public ResultsAnalysisService(RecordStores stores, LabourHoursApi hours, RevenueBookedApi booked, PostingApi posting, ConfigApi config) { this.stores = stores; this.hours = hours; this.booked = booked; this.posting = posting; this.config = config; }

    private RecordStore store() { return stores.of("ps"); }

    static long mulDiv(long a, long b, long c) {
        if (c == 0) return 0;
        BigInteger n = BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)), d = BigInteger.valueOf(c);
        BigInteger[] qr = n.multiply(BigInteger.TWO).add(d).divideAndRemainder(d.multiply(BigInteger.TWO));
        return qr[0].longValueExact();
    }

    /** Progress in basis points and the revenue recognised to date for one contract. */
    record Measure(long pctBp, long amount, long costToDate, long hoursMilli) {}

    private Measure measure(Doc rc, LocalDate end, List<String> warnings, Set<String> excluded) {
        Map<String, Object> d = rc.data();
        long price = Data.lng(d, "transactionPrice"), pct = 0, cost = 0, h = 0;
        String method = Data.str(d, "method"), project = Data.str(d, "project");
        LocalDate start = LocalDate.parse(Data.str(d, "startDate"));
        if (project != null && ("COST_TO_COST".equals(method) || "POINT_IN_TIME".equals(method))) cost = costToDate(project, rc.currency(), end, excluded, true, warnings);
        switch (method) {
            case "POINT_IN_TIME" -> pct = Data.str(d, "controlDate") != null && !LocalDate.parse(Data.str(d, "controlDate")).isAfter(end) ? 10000 : 0;
            case "COST_TO_COST" -> {
                long est = Data.lng(d, "estTotalCost");
                pct = est <= 0 ? 0 : Math.min(10000, mulDiv(cost, 10000, est));
                if (est > price) warnings.add("Estimated total cost " + est + " exceeds the price " + price + ": a loss-making contract; the provision for the expected loss is not built (approval A-1333).");
                if (cost > est) warnings.add("Cost to date " + cost + " exceeds the estimated total cost " + est + ": revise the estimate.");
                if (project != null) labourWarning(project, end, warnings);
            }
            case "INPUT_HOURS" -> {
                boolean billableOnly = "BILLABLE".equalsIgnoreCase(config.string(FiRevenue.CFG_HOURS_BASIS, rc.companyCode()));
                for (LabourHoursApi.Entry e : hours.approvedHours(project, null, end)) if (project.equals(LabourCostService.projectOf(e.activity())) && (!billableOnly || Boolean.TRUE.equals(e.billable()))) h += e.hoursMilli();
                long est = Data.lng(d, "estTotalHours") * 1000;
                pct = est <= 0 ? 0 : Math.min(10000, mulDiv(h, 10000, est));
                if (h > est) warnings.add("Hours to date exceed the estimated total hours: revise the estimate.");
            }
            case "MILESTONE" -> { for (Map<String, Object> l : Data.lines(d)) if (Data.str(l, "achievedOn") != null && !LocalDate.parse(Data.str(l, "achievedOn")).isAfter(end)) pct += Data.lng(l, "weightBp"); pct = Math.min(10000, pct); }
            case "RATABLE" -> {
                LocalDate last = LocalDate.parse(Data.str(d, "endDate"));
                long total = ChronoUnit.DAYS.between(start, last) + 1, done = end.isBefore(start) ? 0 : Math.min(total, ChronoUnit.DAYS.between(start, end) + 1);
                pct = mulDiv(done, 10000, total);
            }
            default -> warnings.add("Unknown method " + method + ".");
        }
        if (start.isAfter(end)) pct = 0;
        return new Measure(pct, mulDiv(price, pct, 10000), cost, h);
    }

    private long costToDate(String project, String currency, LocalDate end, Set<String> excluded, boolean includeLabour, List<String> warnings) {
        long sum = 0, other = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).status("POSTED").limit(500_000))) {
            if (c.docDate() == null || c.docDate().isAfter(end)) continue;
            if (excluded.contains(Data.str(c.data(), "costElement"))) continue;
            if (!includeLabour && LabourCostService.SOURCE.equals(Data.str(c.data(), "source"))) continue;
            if (!currency.equals(c.currency())) { other += c.amount(); continue; }
            sum += c.amount();
        }
        if (other != 0) warnings.add("Project cost of " + other + " in another currency than the contract is NOT counted.");
        return sum;
    }

    private void labourWarning(String project, LocalDate end, List<String> warnings) {
        long h = 0;
        for (LabourHoursApi.Entry e : hours.approvedHours(project, null, end)) if (project.equals(LabourCostService.projectOf(e.activity()))) h += e.hoursMilli();
        if (h > 0 && store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).status("POSTED").limit(500_000)).stream().noneMatch(c -> LabourCostService.SOURCE.equals(Data.str(c.data(), "source"))))
            warnings.add("Approved hours exist on project " + project + " but no labour cost is booked (ps.labour_cost.enabled): the cost-to-cost progress leaves the labour out.");
    }

    /** The analysis at a period end: rows per contract, what billing credited to revenue, the asset or liability to post, warnings, and billing that cannot be attributed to one contract. Read only. */
    public Map<String, Object> analyse(String company, LocalDate end, Principal by) {
        if (company == null || company.isBlank() || end == null) throw new PlatformException.Invalid("Give the company code and the period end.");
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        Set<String> excluded = Set.copyOf(config.stringList(FiRevenue.CFG_EXCLUDED_COSTS, company));
        boolean wipOn = config.bool(FiRevenue.CFG_WIP_ENABLED, company), wipLabour = config.bool(FiRevenue.CFG_WIP_LABOUR, company);
        List<Doc> contracts = new ArrayList<>();
        for (String st : List.of("ACTIVE", "COMPLETED")) contracts.addAll(store().list(RecordStore.Query.of(PsRevenue.REVCONTRACT).company(company).status(st).limit(50_000)));
        Map<String, Integer> perProject = new LinkedHashMap<>();
        for (Doc c : contracts) if (Data.str(c.data(), "project") != null) perProject.merge(Data.str(c.data(), "project"), 1, Integer::sum);
        Map<String, Long> billedBy = new LinkedHashMap<>();
        Map<String, Long> unattributed = new LinkedHashMap<>();
        List<String> global = new ArrayList<>();
        Map<String, Doc> byNumber = new LinkedHashMap<>();
        contracts.forEach(c -> byNumber.put(c.number(), c));
        for (RevenueBookedApi.Booked b : booked.booked(company, end)) {
            String target = b.revenueContract();
            if (target != null) {
                Doc c = byNumber.get(target);
                if (c == null) { global.add("Document " + b.document() + " names revenue contract " + target + ", which is not active or completed: its revenue is not counted."); continue; }
                if (!c.currency().equals(b.currency())) { global.add("Document " + b.document() + " is in " + b.currency() + " but contract " + target + " in " + c.currency() + ": not counted."); continue; }
                billedBy.merge(target, b.revenue(), Long::sum);
            } else if (b.project() != null && perProject.containsKey(b.project())) {
                if (perProject.get(b.project()) > 1) { unattributed.merge(b.project(), b.revenue(), Long::sum); continue; }
                Doc c = contracts.stream().filter(x -> b.project().equals(Data.str(x.data(), "project"))).findFirst().orElseThrow();
                if (!c.currency().equals(b.currency())) { global.add("Document " + b.document() + " is in " + b.currency() + " but contract " + c.number() + " in " + c.currency() + ": not counted."); continue; }
                billedBy.merge(c.number(), b.revenue(), Long::sum);
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long assets = 0, liabilities = 0, wip = 0;
        for (Doc c : contracts) {
            List<String> w = new ArrayList<>();
            Measure m = measure(c, end, w, excluded);
            long billed = billedBy.getOrDefault(c.number(), 0L), diff = m.amount() - billed, price = Data.lng(c.data(), "transactionPrice");
            if (billed > price) w.add("Revenue billed " + billed + " exceeds the transaction price " + price + ": check the invoices, or the price needs a contract modification (not built, approval A-1333).");
            String method = Data.str(c.data(), "method");
            String liabKey = "RATABLE".equals(method) ? "DEFERRED_REVENUE" : "CONTRACT_LIABILITY";
            long asset = Math.max(diff, 0), liab = Math.max(-diff, 0), wipAmt = 0;
            if (wipOn && "POINT_IN_TIME".equals(method) && m.amount() == 0 && Data.str(c.data(), "project") != null) wipAmt = costToDate(Data.str(c.data(), "project"), c.currency(), end, excluded, wipLabour, w);
            assets += asset; liabilities += liab; wip += wipAmt;
            rows.add(Data.mapOf("contract", c.number(), "name", Data.str(c.data(), "name"), "project", Data.str(c.data(), "project") == null ? "" : Data.str(c.data(), "project"), "method", method, "currency", c.currency(), "price", price,
                    "progressBp", m.pctBp(), "recognisedToDate", m.amount(), "billedToDate", billed, "difference", diff, "contractAsset", asset, "contractLiability", liab, "liabilityKey", liabKey, "wip", wipAmt, "costToDate", m.costToDate(), "hoursMilli", m.hoursMilli(),
                    "profitCentre", Data.str(c.data(), "profitCentre") == null ? "" : Data.str(c.data(), "profitCentre"), "warnings", w));
        }
        List<Object> un = new ArrayList<>();
        unattributed.forEach((p, v) -> un.add(Data.mapOf("project", p, "revenueBilled", v, "reason", "The project has more than one revenue contract: name the contract on the invoice (revenueContract).")));
        return Data.mapOf("posts", false, "company", company, "periodEnd", end.toString(), "rows", rows, "unattributed", un, "warnings", global,
                "totals", Data.mapOf("contractAsset", assets, "contractLiability", liabilities, "wip", wip, "contracts", (long) rows.size()),
                "note", "Revenue recognised minus revenue billed, to the period end. Mixed currencies are shown per row, not added. Posting needs the signed method (A-1301). Not built: allocation between obligations, variable consideration, contract modification, expected-loss provision, contract-cost capitalisation beyond the WIP switch (A-1333, A-1334).");
    }

    // ---- the run -------------------------------------------------------------------------------------------------------------

    private void requireSigned(String company) {
        if (!config.bool(FiRevenue.CFG_ENABLED, company)) throw new PlatformException.Conflict("Revenue recognition is switched off (configuration " + FiRevenue.CFG_ENABLED + ", approval A-1301).");
        List<String> p = FiRevenue.signedProblems(config, company);
        if (!p.isEmpty()) throw new PlatformException.Conflict(String.join(" ", p));
    }

    @SuppressWarnings("unchecked")
    Doc calculate(Doc run, Principal by) {
        requireSigned(run.companyCode());
        Map<String, Object> a = analyse(run.companyCode(), LocalDate.parse(Data.str(run.data(), "periodEnd")), by);
        Map<String, Object> m = new LinkedHashMap<>(run.data());
        m.put("rows", a.get("rows")); m.put("totals", a.get("totals")); m.put("warnings", a.get("warnings")); m.put("unattributed", a.get("unattributed"));
        return run.withData(m);
    }

    Doc beforeSave(Doc d) {
        LocalDate s = LocalDate.parse(Data.str(d.data(), "periodStart")), e = LocalDate.parse(Data.str(d.data(), "periodEnd"));
        if (e.isBefore(s)) throw new PlatformException.Invalid("The period ends before it starts.");
        return d;
    }

    /** Posts the run: reverses the previous posted run first (dated this period start), then one posting per contract and direction. */
    @SuppressWarnings("unchecked")
    Doc post(Doc run, Principal by) {
        String company = run.companyCode();
        requireSigned(company);
        LocalDate start = LocalDate.parse(Data.str(run.data(), "periodStart")), end = LocalDate.parse(Data.str(run.data(), "periodEnd"));
        Map<String, Object> a = analyse(company, end, by);
        List<Object> un = (List<Object>) a.get("unattributed");
        if (!un.isEmpty()) throw new PlatformException.Invalid("Billing of a project with several revenue contracts is not attributed to a contract (" + un.size() + " project(s)); name the contract on those invoices before posting.");
        for (Doc prior : store().list(RecordStore.Query.of(PsRevenue.RARUN).company(company).status(PsRevenue.RA_POSTED).limit(1000))) {
            if (prior.number().equals(run.number())) continue;
            if (!LocalDate.parse(Data.str(prior.data(), "periodEnd")).isBefore(start)) throw new PlatformException.Invalid("Run " + prior.number() + " is posted for a period that ends on or after " + start + ": reverse it first.");
            Doc locked = store().findForUpdate(PsRevenue.RARUN, prior.number()).orElseThrow();
            store().update(reverseAll(locked, start, "Superseded by results analysis run " + run.number(), by));
        }
        List<Object> postings = new ArrayList<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) (List<?>) a.get("rows")) {
            Doc c = store().find(PsRevenue.REVCONTRACT, Data.str(r, "contract")).orElseThrow();
            String project = Data.str(c.data(), "project");
            LineDimensions dims = LineDimensions.of(null, Data.str(c.data(), "profitCentre"), null, project, LineDimensions.qualifiedWbs(project, Data.str(c.data(), "wbs")));
            long asset = Data.lng(r, "contractAsset"), liab = Data.lng(r, "contractLiability"), wip = Data.lng(r, "wip");
            if (asset > 0) postings.add(one(run, c, "A", FiRevenue.RA_CONTRACT_ASSET, asset, end, dims, by));
            if (liab > 0) postings.add(one(run, c, "L", "DEFERRED_REVENUE".equals(Data.str(r, "liabilityKey")) ? FiRevenue.RA_DEFERRED_REVENUE : FiRevenue.RA_CONTRACT_LIABILITY, liab, end, dims, by));
            if (wip > 0) postings.add(one(run, c, "W", FiRevenue.RA_WIP, wip, end, dims, by));
        }
        Map<String, Object> m = new LinkedHashMap<>(run.data());
        m.put("rows", a.get("rows")); m.put("totals", a.get("totals")); m.put("warnings", a.get("warnings")); m.put("unattributed", un); m.put("postings", postings); m.put("postedBy", by.username());
        return run.withData(m);
    }

    private Map<String, Object> one(Doc run, Doc c, String kind, String event, long amount, LocalDate date, LineDimensions dims, Principal by) {
        PostingResult r = posting.post(new PostingRequest(event, run.companyCode(), date, c.currency(), "ps", FiRevenue.SOURCE_RA, run.number() + "/" + c.number() + "/" + kind, null,
                "Results analysis " + run.number() + " " + c.number(), run.number(), Map.of(), List.of(new PostingRequest.Item("VALUE", amount)), List.of(), by.username()).withLedgerDimensions(dims));
        return Data.mapOf("contract", c.number(), "kind", kind, "event", event, "amount", amount, "currency", c.currency(), "fiNumber", r.documentNumber(), "fiDocument", r.documentId());
    }

    @SuppressWarnings("unchecked")
    private Doc reverseAll(Doc run, LocalDate date, String reason, Principal by) {
        List<Object> done = new ArrayList<>();
        for (Map<String, Object> p : (List<Map<String, Object>>) (List<?>) (run.data().get("postings") instanceof List<?> l ? l : List.of())) {
            PostingResult r = posting.reverse(new ReversalRequest(run.companyCode(), Data.str(p, "fiNumber"), date, reason, "ps", by.username()));
            done.add(Data.mapOf("fiNumber", Data.str(p, "fiNumber"), "reversal", r.documentNumber()));
        }
        Map<String, Object> m = new LinkedHashMap<>(run.data());
        m.put("reversals", done); m.put("reversedOn", date.toString()); m.put("reversedBy", by.username()); m.put("reverseReason", reason);
        return run.withStatus(PsRevenue.RA_REVERSED).withData(m);
    }

    Doc onTransition(Doc run, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "calculate" -> { return calculate(run, by); }
            case "post" -> { return post(run, by); }
            case "reverse" -> {
                LocalDate on = Data.str(p, "on") != null ? LocalDate.parse(Data.str(p, "on")) : LocalDate.parse(Data.str(run.data(), "periodEnd")).plusDays(1);
                Doc r = reverseAll(run, on, Data.str(p, "reason"), by);
                return r.withStatus(run.status());   // the engine sets the target status
            }
            default -> { return run; }
        }
    }
}
