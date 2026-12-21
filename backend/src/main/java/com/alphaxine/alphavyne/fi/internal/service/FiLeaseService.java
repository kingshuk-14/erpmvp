package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.domain.LeaseMath;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-117 leases (Ind AS 116). At commencement the liability is the present value of the payments at the discount rate of the lease (FI_LEASE_RATE, none ships) and the right-of-use asset is created as a fixed
 * asset of the lease's class (straight line over the lease term, no residual; depreciated by the normal depreciation run, so the class table must be signed off, A-13). Payments are posted one by one, in order, as
 * liability, interest and the settlement account (LEASE_SETTLEMENT, mapped in account determination). A remeasurement replaces the unpaid part of the schedule and adjusts the liability and the asset; a fall
 * larger than the asset goes to profit or loss. Interest of a period is recognised when its payment is booked (a simplification that matters for advance payments only). Lease modification that is a separate
 * lease, termination, short-term and low-value exemptions, variable payments linked to an index and foreign-currency leases are not built. Off by default (fi.lease.enabled).
 */
@Service
public class FiLeaseService {
    private final RecordStores stores;
    private final PostingApi posting;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final NumberingApi numbering;
    private final DocumentLinks links;
    private final Clock clock;

    public FiLeaseService(RecordStores stores, PostingApi posting, ConfigApi config, OrgDirectory org, NumberingApi numbering, DocumentLinks links, Clock clock) {
        this.stores = stores; this.posting = posting; this.config = config; this.org = org; this.numbering = numbering; this.links = links; this.clock = clock;
    }

    private RecordStore st() { return stores.of("fi"); }

    private void require(String company) { if (!config.bool(FiW3Assets.CFG_LEASE, company)) throw new PlatformException.Conflict("Leases are switched off (" + FiW3Assets.CFG_LEASE + ")."); }

    static int months(String freq) {
        return switch (freq == null ? "" : freq) { case "MONTHLY" -> 1; case "QUARTERLY" -> 3; case "HALF_YEARLY" -> 6; case "ANNUAL" -> 12; default -> throw new PlatformException.Invalid("Choose a payment frequency."); };
    }

    Doc beforeSave(Doc d) {
        String local = org.companyCurrency(d.companyCode()).orElse(null);
        if (local != null && !local.equals(d.currency())) throw new PlatformException.Invalid("A lease is kept in the company currency (" + local + "); foreign-currency leases are not supported.");
        long term = Data.lng(d.data(), "termMonths");
        int m = months(Data.str(d.data(), "frequency"));
        if (term <= 0 || term % m != 0) throw new PlatformException.Invalid("The lease term must be a whole number of payment periods (" + m + " months each).");
        if (Data.lng(d.data(), "paymentAmount") <= 0) throw new PlatformException.Invalid("The payment must be positive.");
        for (String f : new String[] {"initialDirectCosts", "prepaidAmount", "incentives", "escalationBp"}) if (Data.lng(d.data(), f) < 0) throw new PlatformException.Invalid(f + " cannot be negative.");
        return d;
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        require(d.companyCode());
        return switch (action) {
            case "commence" -> commence(d, by);
            case "pay" -> pay(d, params, by);
            case "remeasure" -> remeasure(d, params, by);
            case "end" -> end(d);
            default -> throw new PlatformException.Invalid("Unknown action " + action);
        };
    }

    private Doc rate(String code, LocalDate on) {
        Doc r = W3.ref(stores, FiW3Assets.LEASE_RATE, code);
        if (r == null || !"ACTIVE".equals(r.status())) throw new PlatformException.Invalid("Discount rate " + code + " does not exist or is switched off.");
        if (!W3.inForce(r, on)) throw new PlatformException.Conflict("Discount rate " + code + " does not apply to a lease starting on " + on + ".");
        if (Data.lng(r.data(), "annualRateBp") <= 0) throw new PlatformException.Invalid("Discount rate " + code + " has no rate.");
        return r;
    }

    private static List<Map<String, Object>> rows(List<LeaseMath.Row> rs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (LeaseMath.Row r : rs) out.add(Data.mapOf("no", (long) r.no(), "periodStart", r.periodStart().toString(), "paymentDate", r.paymentDate().toString(), "opening", r.opening(), "interest", r.interest(), "payment", r.payment(), "closing", r.closing(), "paid", false));
        return out;
    }

    private boolean exempt(Doc d) { return Data.str(d.data(), "exemption") != null && !Data.str(d.data(), "exemption").isBlank(); }

    /** A lease that the company chooses not to recognise (short term, or of low value): no right-of-use asset, no liability; the payments are expensed when paid. The limits are configuration; unset refuses. */
    private Doc commenceExempt(Doc d) {
        String kind = Data.str(d.data(), "exemption");
        int m = months(Data.str(d.data(), "frequency"));
        int n = (int) (Data.lng(d.data(), "termMonths") / m);
        if ("SHORT_TERM".equals(kind)) {
            long max = config.number(FiW3Assets.CFG_LEASE_SHORT_MONTHS, d.companyCode());
            if (max <= 0) throw new PlatformException.Conflict("The short-term limit is not set (" + FiW3Assets.CFG_LEASE_SHORT_MONTHS + "); the lease cannot be exempted.");
            if (Data.lng(d.data(), "termMonths") > max) throw new PlatformException.Invalid("The term of " + Data.lng(d.data(), "termMonths") + " months is above the short-term limit of " + max + ".");
        } else if ("LOW_VALUE".equals(kind)) {
            long max = config.number(FiW3Assets.CFG_LEASE_LOW_VALUE, d.companyCode());
            if (max <= 0) throw new PlatformException.Conflict("The low-value limit is not set (" + FiW3Assets.CFG_LEASE_LOW_VALUE + "); the lease cannot be exempted.");
            long value = Data.lng(d.data(), "underlyingValue");
            if (value <= 0) throw new PlatformException.Invalid("A low-value exemption needs the value of the underlying asset when new.");
            if (value > max) throw new PlatformException.Invalid("The underlying asset value " + value + " is above the low-value limit of " + max + ".");
        } else throw new PlatformException.Invalid("The exemption is SHORT_TERM or LOW_VALUE.");
        LocalDate start = LocalDate.parse(Data.str(d.data(), "commencementDate"));
        List<Long> pays = LeaseMath.payments(Data.lng(d.data(), "paymentAmount"), Data.lng(d.data(), "escalationBp"), n, m, 0);
        List<Map<String, Object>> sched = new ArrayList<>();
        boolean advance = "ADVANCE".equals(Data.str(d.data(), "timing"));
        for (int k = 0; k < pays.size(); k++) {
            LocalDate ps = start.plusMonths((long) k * m);
            sched.add(Data.mapOf("no", (long) (k + 1), "periodStart", ps.toString(), "paymentDate", (advance ? ps : ps.plusMonths(m)).toString(), "opening", 0L, "interest", 0L, "payment", pays.get(k), "closing", 0L, "paid", false));
        }
        Map<String, Object> data = W3.copy(d.data());
        data.put("schedule", sched); data.put("annualRateBp", 0L); data.put("initialLiability", 0L); data.put("liability", 0L); data.put("rouAmount", 0L); data.put("paidThrough", 0L);
        return d.withData(data).withAmount(0);
    }

    private Doc commence(Doc d, Principal by) {
        beforeSave(d);
        if (exempt(d)) return commenceExempt(d);
        if (Data.str(d.data(), "rateCode") == null || Data.str(d.data(), "rouClass") == null) throw new PlatformException.Invalid("A lease that is recognised needs the discount rate record and the asset class of the right-of-use asset.");
        LocalDate start = LocalDate.parse(Data.str(d.data(), "commencementDate"));
        Doc rate = rate(Data.str(d.data(), "rateCode"), start);
        long bp = Data.lng(rate.data(), "annualRateBp");
        int m = months(Data.str(d.data(), "frequency"));
        int n = (int) (Data.lng(d.data(), "termMonths") / m);
        boolean advance = "ADVANCE".equals(Data.str(d.data(), "timing"));
        List<Long> pays = LeaseMath.payments(Data.lng(d.data(), "paymentAmount"), Data.lng(d.data(), "escalationBp"), n, m, 0);
        long pv = LeaseMath.presentValue(pays, bp, m, advance);
        long direct = Data.lng(d.data(), "initialDirectCosts"), prepaid = Data.lng(d.data(), "prepaidAmount"), incentives = Data.lng(d.data(), "incentives");
        long rou = pv + direct + prepaid - incentives;
        if (pv <= 0 || rou <= 0) throw new PlatformException.Invalid("The right-of-use asset would not be positive (liability " + pv + ").");
        String cls = Data.str(d.data(), "rouClass");
        Doc c = W3.ref(stores, "ASSET_CLASS", cls);
        if (c == null || !"ACTIVE".equals(c.status())) throw new PlatformException.Invalid("Asset class " + cls + " does not exist or is switched off.");
        List<PostingRequest.Item> items = new ArrayList<>();
        items.add(new PostingRequest.Item("ROU", rou)); items.add(new PostingRequest.Item("LIABILITY", pv));
        if (direct + prepaid > 0) items.add(new PostingRequest.Item("PAID", direct + prepaid));
        if (incentives > 0) items.add(new PostingRequest.Item("INCENTIVE", incentives));
        PostingResult r = posting.post(new PostingRequest(FiW3Assets.EV_LEASE_COMMENCEMENT, d.companyCode(), start, d.currency(), "fi", "FI_LEASE", d.number() + "/START", null, "Lease commencement " + d.number(), Data.str(d.data(), "lessor"),
                Map.of("materialGroup", cls), items, List.of(new DocumentRef("FI_LEASE", d.number())), by.username()));
        Instant now = clock.instant();
        String no = numbering.next("FI_" + FiDocTypes.ASSET, "*", 0);
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("companyCode", d.companyCode()); a.put("assetClass", cls); a.put("description", "Right of use: " + Data.str(d.data(), "description")); a.put("acquisitionDate", start.toString()); a.put("currency", d.currency());
        a.put("acquisitionCost", rou); a.put("residualValue", 0L); a.put("method", "STRAIGHT_LINE"); a.put("lifeMonths", Data.lng(d.data(), "termMonths")); a.put("accumDep", 0L); a.put("accumDep2", 0L);
        a.put("monthsDepreciated", 0L); a.put("revalAdj", 0L); a.put("capitalisedDoc", r.documentId()); a.put("leaseSource", d.number());
        st().insert(new Doc(0, FiDocTypes.ASSET, no, d.companyCode(), "ACTIVE", null, start, d.currency(), rou, a, by.username(), now, by.username(), now, 0));
        links.link(new DocumentRef("FI_LEASE", d.number()), new DocumentRef(BusinessEvents.FI_DOCUMENT, r.documentId()), DocumentLinks.Kind.FOLLOW_ON, d.companyCode(), by.username());
        Map<String, Object> data = W3.copy(d.data());
        data.put("schedule", rows(LeaseMath.schedule(start, 1, pv, pays, bp, m, advance)));
        data.put("annualRateBp", bp); data.put("initialLiability", pv); data.put("liability", pv); data.put("rouAmount", rou); data.put("rouAsset", no); data.put("paidThrough", 0L); data.put("commencementDocument", r.documentNumber());
        return d.withData(data).withAmount(pv);
    }

    private Doc pay(Doc d, Map<String, Object> p, Principal by) {
        long no = Data.lng(p, "payment"), done = Data.lng(d.data(), "paidThrough");
        if (no != done + 1) throw new PlatformException.Invalid("Payments are posted in order: the next one is " + (done + 1) + ".");
        List<Map<String, Object>> sched = W3.list(d.data(), "schedule");
        Map<String, Object> row = sched.stream().filter(x -> Data.lng(x, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("Payment " + no + " is not in the schedule."));
        long pay = Data.lng(row, "payment"), interest = Data.lng(row, "interest"), principal = pay - interest;
        if (exempt(d)) {
            LocalDate edate = LocalDate.parse(Data.str(p, "postingDate"));
            PostingResult er = posting.post(new PostingRequest(FiW3Assets.EV_LEASE_EXEMPT_PAYMENT, d.companyCode(), edate, d.currency(), "fi", "FI_LEASE", d.number() + "/PAY/" + no, null, "Exempt lease payment " + no + " " + d.number(), Data.str(d.data(), "lessor"),
                    Map.of(), List.of(new PostingRequest.Item("AMOUNT", pay)), List.of(new DocumentRef("FI_LEASE", d.number())), by.username()));
            row.put("paid", true); row.put("postedOn", edate.toString()); row.put("financeDocument", er.documentNumber());
            Map<String, Object> ed = W3.copy(d.data());
            ed.put("schedule", sched); ed.put("paidThrough", no);
            return d.withData(ed);
        }
        List<PostingRequest.Item> items = new ArrayList<>();
        if (principal > 0) items.add(new PostingRequest.Item("PRINCIPAL", principal));
        if (interest > 0) items.add(new PostingRequest.Item("INTEREST", interest));
        items.add(new PostingRequest.Item("PAYMENT", pay));
        LocalDate date = LocalDate.parse(Data.str(p, "postingDate"));
        PostingResult r = posting.post(new PostingRequest(FiW3Assets.EV_LEASE_PAYMENT, d.companyCode(), date, d.currency(), "fi", "FI_LEASE", d.number() + "/PAY/" + no, null, "Lease payment " + no + " " + d.number(), Data.str(d.data(), "lessor"),
                Map.of("materialGroup", Data.str(d.data(), "rouClass")), items, List.of(new DocumentRef("FI_LEASE", d.number())), by.username()));
        row.put("paid", true); row.put("postedOn", date.toString()); row.put("financeDocument", r.documentNumber());
        Map<String, Object> data = W3.copy(d.data());
        data.put("schedule", sched); data.put("paidThrough", no); data.put("liability", Data.lng(row, "closing"));
        return d.withData(data);
    }

    private Doc remeasure(Doc d, Map<String, Object> p, Principal by) {
        if (exempt(d)) throw new PlatformException.Invalid("An exempt lease has no liability to remeasure.");
        long done = Data.lng(d.data(), "paidThrough");
        List<Map<String, Object>> sched = W3.list(d.data(), "schedule");
        int total = sched.size();
        if (done >= total) throw new PlatformException.Invalid("Every payment has been posted: nothing is left to remeasure.");
        LocalDate eff = LocalDate.parse(Data.str(p, "effectiveDate"));
        int m = months(Data.str(d.data(), "frequency"));
        boolean advance = "ADVANCE".equals(Data.str(d.data(), "timing"));
        Map<String, Object> next = sched.get((int) done);
        LocalDate periodStart = LocalDate.parse(Data.str(next, "periodStart"));
        long newTerm = p.get("newTermMonths") == null ? 0 : Data.lng(p, "newTermMonths");
        int periods = newTerm > 0 ? (int) (newTerm / m) : total - (int) done;
        if (newTerm > 0 && newTerm % m != 0) throw new PlatformException.Invalid("The new remaining term must be a whole number of payment periods (" + m + " months each).");
        long newPay = p.get("newPaymentAmount") == null ? 0 : Data.lng(p, "newPaymentAmount");
        long bp = Data.lng(d.data(), "annualRateBp");
        String newRate = Data.str(p, "newRateCode");
        if (newRate != null && !newRate.isBlank()) bp = Data.lng(rate(newRate.trim().toUpperCase(java.util.Locale.ROOT), eff).data(), "annualRateBp");
        else if (newTerm > 0) throw new PlatformException.Invalid("A change of the lease term needs the discount rate at the effective date: name the new rate record.");
        long first = newPay > 0 ? newPay : Data.lng(next, "payment");
        List<Long> pays = LeaseMath.payments(first, Data.lng(d.data(), "escalationBp"), periods, m, 0);
        long carrying = Data.lng(d.data(), "liability"), nl = LeaseMath.presentValue(pays, bp, m, advance), delta = nl - carrying;
        if (delta == 0 && newTerm == 0 && newPay == 0) throw new PlatformException.Invalid("Nothing changes: give a new term, a new payment or a new rate.");
        Doc rou = st().findForUpdate(FiDocTypes.ASSET, Data.str(d.data(), "rouAsset")).orElseThrow(() -> new PlatformException.Conflict("The right-of-use asset " + Data.str(d.data(), "rouAsset") + " is missing."));
        long rouNbv = W3.gross(rou) - Data.lng(rou.data(), "accumDep");
        List<PostingRequest.Item> items = new ArrayList<>();
        long rouChange = 0, toPl = 0;
        if (delta > 0) { items.add(new PostingRequest.Item("INCREASE", delta)); rouChange = delta; }
        else if (delta < 0) {
            long dec = -delta, fromRou = Math.min(dec, Math.max(rouNbv, 0));
            toPl = dec - fromRou;
            items.add(new PostingRequest.Item("DECREASE", dec));
            if (fromRou > 0) items.add(new PostingRequest.Item("DECREASE_ROU", fromRou));
            if (toPl > 0) items.add(new PostingRequest.Item("DECREASE_PL", toPl));
            rouChange = -fromRou;
        }
        String ref = null;
        if (!items.isEmpty()) {
            PostingResult r = posting.post(new PostingRequest(FiW3Assets.EV_LEASE_REMEASUREMENT, d.companyCode(), eff, d.currency(), "fi", "FI_LEASE", d.number() + "/REMEASURE/" + eff + "/" + done, null, "Lease remeasurement " + d.number(), Data.str(p, "reason"),
                    Map.of("materialGroup", Data.str(d.data(), "rouClass")), items, List.of(new DocumentRef("FI_LEASE", d.number())), by.username()));
            ref = r.documentNumber();
        }
        Instant now = clock.instant();
        Map<String, Object> ad = W3.copy(rou.data());
        ad.put("acquisitionCost", Data.lng(rou.data(), "acquisitionCost") + rouChange);
        long doneMonths = Data.lng(rou.data(), "monthsDepreciated");
        ad.put("lifeMonths", doneMonths + (long) periods * m);
        W3.update(st(), W3.replace(rou, rou.status(), ad, by.username(), now).withAmount(Data.lng(ad, "acquisitionCost")));
        List<LeaseMath.Row> fresh = LeaseMath.schedule(periodStart, (int) done + 1, nl, pays, bp, m, advance);
        List<Map<String, Object>> kept = new ArrayList<>(sched.subList(0, (int) done));
        kept.addAll(rows(fresh));
        Map<String, Object> data = W3.copy(d.data());
        data.put("schedule", kept); data.put("liability", nl); data.put("annualRateBp", bp);
        List<Map<String, Object>> hist = W3.list(d.data(), "remeasurements");
        hist.add(Data.mapOf("date", eff.toString(), "before", carrying, "after", nl, "rouChange", rouChange, "profitOrLoss", toPl, "reason", Data.str(p, "reason"), "financeDocument", ref));
        data.put("remeasurements", hist);
        return d.withData(data);
    }

    private Doc end(Doc d) {
        long done = Data.lng(d.data(), "paidThrough");
        if (done < W3.list(d.data(), "schedule").size() || Data.lng(d.data(), "liability") != 0) throw new PlatformException.Invalid("The lease cannot end while payments are unposted or a liability is left (" + Data.lng(d.data(), "liability") + "); early termination is not built.");
        return d;
    }

    // ---- reports -------------------------------------------------------------------------------------------------------------

    public Map<String, Object> schedule(String number) {
        Doc d = st().find(FiW3Assets.LEASE, number).orElseThrow(() -> new PlatformException.Invalid("Lease " + number + " does not exist."));
        return Data.mapOf("lease", d.number(), "companyCode", d.companyCode(), "status", d.status(), "annualRateBp", Data.lng(d.data(), "annualRateBp"), "initialLiability", Data.lng(d.data(), "initialLiability"),
                "liability", Data.lng(d.data(), "liability"), "rouAsset", Data.str(d.data(), "rouAsset"), "rouAmount", Data.lng(d.data(), "rouAmount"), "schedule", W3.list(d.data(), "schedule"), "remeasurements", W3.list(d.data(), "remeasurements"));
    }

    /** Maturity analysis of the unposted payments (undiscounted) and the current and non-current liability at a date, for all active leases of a company. */
    public Map<String, Object> maturity(String company, LocalDate asOf) {
        long b1 = 0, b2 = 0, b3 = 0, current = 0, liability = 0, rouCost = 0, rouAcc = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc d : st().list(RecordStore.Query.of(FiW3Assets.LEASE).company(company).status("ACTIVE").limit(5000))) {
            long l1 = 0, l2 = 0, l3 = 0, cur = 0;
            for (Map<String, Object> r : W3.list(d.data(), "schedule")) {
                if (Data.bool(r, "paid")) continue;
                LocalDate pd = LocalDate.parse(Data.str(r, "paymentDate"));
                long pay = Data.lng(r, "payment"), principal = pay - Data.lng(r, "interest");
                if (!pd.isAfter(asOf.plusYears(1))) { l1 += pay; cur += principal; } else if (!pd.isAfter(asOf.plusYears(5))) l2 += pay; else l3 += pay;
            }
            long liab = Data.lng(d.data(), "liability");
            Doc rou = st().find(FiDocTypes.ASSET, Data.str(d.data(), "rouAsset")).orElse(null);
            long cost = rou == null ? 0 : W3.gross(rou), acc = rou == null ? 0 : Data.lng(rou.data(), "accumDep");
            rows.add(Data.mapOf("lease", d.number(), "description", Data.str(d.data(), "description"), "liability", liab, "currentPortion", cur, "nonCurrentPortion", liab - cur, "within1y", l1, "from1to5y", l2, "after5y", l3, "rouNetBookValue", cost - acc));
            b1 += l1; b2 += l2; b3 += l3; current += cur; liability += liab; rouCost += cost; rouAcc += acc;
        }
        return Data.mapOf("companyCode", company, "asOf", asOf.toString(), "rows", rows, "within1y", b1, "from1to5y", b2, "after5y", b3, "liability", liability, "currentPortion", current, "nonCurrentPortion", liability - current,
                "rouCost", rouCost, "rouAccumulated", rouAcc, "rouNetBookValue", rouCost - rouAcc, "note", "Undiscounted payments by period of maturity; the current portion is the principal repaid within twelve months of the date.");
    }

}
