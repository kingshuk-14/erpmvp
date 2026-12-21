package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import com.alphaxine.alphavyne.sd.api.SdW2;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wave W2 Sales rules: credit review cases (SD-045), commissions (SD-084), rebates (SD-028), export realisation tracking (SD-067) and schedule lines (SD-019). Each runs only while its switch is on. Nothing here posts to the ledger:
 * a commission statement and a rebate settlement are figures and, for a rebate, an optional draft credit memo request that Sales submits and approves like any other.
 */
@Service
public class SdW2Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Supplier<DocEngine> engines;
    private final Clock clock;
    private final AuditLog audit;

    @Autowired
    public SdW2Service(RecordStores stores, ConfigApi config, @Lazy DocEngine engine, Clock clock, AuditLog audit) { this(stores, config, () -> engine, clock, audit); }

    public SdW2Service(RecordStores stores, ConfigApi config, Supplier<DocEngine> engines, Clock clock, AuditLog audit) { this.stores = stores; this.config = config; this.engines = engines; this.clock = clock; this.audit = audit; }

    private RecordStore sd() { return stores.of("sd"); }

    private DocEngine engine() { return engines.get(); }

    private LocalDate today() { return LocalDate.now(clock); }

    private void requireOn(String key, String what) { if (!config.bool(key, null)) throw new PlatformException.Conflict(what + " is switched off (configuration " + key + ")."); }

    private static long pct(long base, long bp) { return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact(); }

    // ---- SD-045 credit review cases ------------------------------------------------------------------------------------------------------------

    private Doc profile(String customer) { return sd().find("ref." + SdDocTypes.CREDIT_PROFILE, customer).orElse(null); }

    public Doc creditCaseSave(Doc d, boolean creating) {
        requireOn(SdW2.CFG_CREDIT_CASE, "Credit review cases");
        String cust = Data.str(d.data(), "customer");
        Doc p = profile(cust);
        if (p == null) throw new PlatformException.Invalid("Customer " + cust + " has no credit profile; create the profile (Admin Console, Customer credit profiles) before reviewing its limit.");
        if (Data.lng(d.data(), "requestedLimit") < 0) throw new PlatformException.Invalid("The limit asked for cannot be negative.");
        return d.put("currentLimit", Data.lng(p.data(), "limit"));
    }

    /** Approve applies the limit (and class) to the profile and stamps the review date; the approver cannot be the person who made the case (unless sd.creditcase.allow_self_approval). Reject keeps the profile as it is. */
    public Doc creditCaseDecide(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("submit".equals(action)) return d;
        if (!config.bool(SdW2.CFG_CREDIT_CASE_SELF, null) && by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The person who made the credit review cannot decide it.");
        Doc d2 = d.put("decidedBy", by.username()).put("decidedOn", today().toString()).put("decisionNote", Data.str(p, "note"));
        if ("reject".equals(action)) return d2;
        Doc prof = sd().findForUpdate("ref." + SdDocTypes.CREDIT_PROFILE, Data.str(d.data(), "customer")).orElseThrow(() -> new PlatformException.Conflict("The credit profile of " + Data.str(d.data(), "customer") + " no longer exists."));
        Map<String, Object> pd = new LinkedHashMap<>(prof.data());
        pd.put("limit", Data.lng(d.data(), "requestedLimit")); pd.put("reviewedOn", today().toString());
        if (Data.str(d.data(), "riskClass") != null) pd.put("riskClass", Data.str(d.data(), "riskClass"));
        sd().update(prof.withData(pd));
        audit.record(AuditEvent.of(by.username(), "sd", "CREDIT_LIMIT_CHANGED", SdDocTypes.CREDIT_PROFILE, prof.number()).withDetail(Data.lng(prof.data(), "limit") + " -> " + Data.lng(d.data(), "requestedLimit") + " by case " + d.number()));
        return d2.put("currentLimit", Data.lng(prof.data(), "limit")).put("appliedLimit", Data.lng(d.data(), "requestedLimit"));
    }

    /** The cases of a customer in order, with the limit before and after each approved one. */
    public List<Map<String, Object>> creditHistory(String customer) {
        List<Doc> cases = new ArrayList<>(sd().list(RecordStore.Query.of(SdW2.CREDIT_CASE).partner(customer).limit(5000)));
        cases.sort(Comparator.comparing(Doc::number));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc c : cases) rows.add(Data.mapOf("case", c.number(), "status", c.status(), "reviewDate", String.valueOf(Data.str(c.data(), "docDate")), "limitBefore", Data.lng(c.data(), "currentLimit"), "limitAsked", Data.lng(c.data(), "requestedLimit"),
                "limitApplied", c.data().get("appliedLimit") == null ? null : Data.lng(c.data(), "appliedLimit"), "rating", String.valueOf(Data.str(c.data(), "rating")), "decidedBy", String.valueOf(Data.str(c.data(), "decidedBy")), "reason", String.valueOf(Data.str(c.data(), "reason"))));
        return rows;
    }

    // ---- sales figures shared by commissions and rebates -----------------------------------------------------------------------------------------

    /** One document that counts as sales: its kind, number, date, customer, currency, net (a credit memo is negative) and the salesperson found on it or on its order. */
    record Sale(String kind, String number, LocalDate date, String customer, String currency, long net, String salesperson) {}

    private String orderSalesperson(String order) { return order == null ? null : sd().find(SdDocTypes.ORDER, order).map(o -> Data.str(o.data(), "salesperson")).orElse(null); }

    List<Sale> sales(String company, LocalDate from, LocalDate to, boolean creditMemos) {
        List<Sale> out = new ArrayList<>();
        for (Doc b : sd().list(RecordStore.Query.of(SdDocTypes.BILLING).status("POSTED").company(company).limit(100_000))) {
            if (b.docDate() == null || b.docDate().isBefore(from) || b.docDate().isAfter(to)) continue;
            out.add(new Sale(SdDocTypes.BILLING, b.number(), b.docDate(), b.partnerId(), b.currency(), Data.lng(b.data(), "net"), orderSalesperson(Data.str(b.data(), "salesOrder"))));
        }
        for (Doc s : sd().list(RecordStore.Query.of(SdRevenue.SVCINV).status("POSTED").company(company).limit(100_000))) {
            if (s.docDate() == null || s.docDate().isBefore(from) || s.docDate().isAfter(to)) continue;
            out.add(new Sale(SdRevenue.SVCINV, s.number(), s.docDate(), s.partnerId(), s.currency(), Data.lng(s.data(), "net"), Data.str(s.data(), "salesperson")));
        }
        if (creditMemos) for (Doc c : sd().list(RecordStore.Query.of(SdDocTypes.CREDIT_MEMO).status("POSTED").company(company).limit(100_000))) {
            if (c.docDate() == null || c.docDate().isBefore(from) || c.docDate().isAfter(to)) continue;
            Doc rt = sd().find(SdDocTypes.RETURN, String.valueOf(Data.str(c.data(), "returnDoc"))).orElse(null);
            Doc bill = rt == null ? null : sd().find(SdDocTypes.BILLING, String.valueOf(Data.str(rt.data(), "billing"))).orElse(null);
            out.add(new Sale(SdDocTypes.CREDIT_MEMO, c.number(), c.docDate(), bill == null ? c.partnerId() : bill.partnerId(), c.currency(), -Data.lng(c.data(), "net"), bill == null ? null : orderSalesperson(Data.str(bill.data(), "salesOrder"))));
        }
        return out;
    }

    // ---- SD-084 commissions ---------------------------------------------------------------------------------------------------------------------------

    private Doc plan(String salesperson, String customer, LocalDate on) {
        Doc best = null;
        for (Doc p : sd().list(RecordStore.Query.of("ref." + SdW2.COMMISSION_PLAN).status("ACTIVE").limit(5000))) {
            if (!salesperson.equals(Data.str(p.data(), "salesperson"))) continue;
            String c = Data.str(p.data(), "customer"), vf = Data.str(p.data(), "validFrom"), vt = Data.str(p.data(), "validTo");
            if ((c != null && !c.equals(customer)) || (vf != null && on.isBefore(LocalDate.parse(vf))) || (vt != null && on.isAfter(LocalDate.parse(vt)))) continue;
            if (best == null || (c != null && Data.str(best.data(), "customer") == null)) best = p;
        }
        return best;
    }

    private Set<String> onLiveStatements(String salesperson) {
        Set<String> used = new HashSet<>();
        for (Doc s : sd().list(RecordStore.Query.of(SdW2.COMMISSION_STMT).limit(20000))) {
            if ("CANCELLED".equals(s.status()) || !salesperson.equals(Data.str(s.data(), "salesperson"))) continue;
            for (Map<String, Object> l : Data.lines(s.data())) used.add(Data.str(l, "docKind") + ":" + Data.str(l, "document"));
        }
        return used;
    }

    public record Commission(List<Map<String, Object>> lines, long base, long commission, List<String> skipped) {}

    /** The commission of a salesperson on the sales of a period, as the statement would hold it. Documents already on a live statement, in another currency or without a matching plan are left out and named. */
    public Commission commission(String company, String salesperson, LocalDate from, LocalDate to, String currency) {
        requireOn(SdW2.CFG_COMMISSION, "Commissions");
        if (salesperson == null || salesperson.isBlank()) throw new PlatformException.Invalid("Name the salesperson.");
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period (from, to).");
        Set<String> used = onLiveStatements(salesperson);
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        long base = 0, total = 0;
        for (Sale s : sales(company, from, to, config.bool(SdW2.CFG_COMMISSION_CM, null))) {
            if (!salesperson.equals(s.salesperson())) continue;
            if (used.contains(s.kind() + ":" + s.number())) { skipped.add(s.number() + " is already on a statement"); continue; }
            if (!currency.equals(s.currency())) { skipped.add(s.number() + " is in " + s.currency()); continue; }
            Doc p = plan(salesperson, s.customer(), s.date());
            if (p == null) { skipped.add(s.number() + " has no commission plan on " + s.date()); continue; }
            long rate = Data.lng(p.data(), "rateBp"), c = pct(s.net(), rate);
            lines.add(Data.mapOf("document", s.number(), "docKind", s.kind(), "docDate", s.date().toString(), "customer", s.customer(), "net", s.net(), "rateBp", rate, "commission", c));
            base += s.net(); total += c;
        }
        return new Commission(lines, base, total, skipped);
    }

    /** Creates the statement (a draft) from the preview. */
    @Transactional
    public Doc buildStatement(String company, String salesperson, LocalDate from, LocalDate to, String currency, Principal by) {
        Commission c = commission(company, salesperson, from, to, currency);
        if (c.lines().isEmpty()) throw new PlatformException.Invalid("Nothing to pay commission on for " + salesperson + " in that period." + (c.skipped().isEmpty() ? "" : " Left out: " + String.join("; ", c.skipped()) + "."));
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", company); h.put("salesperson", salesperson); h.put("fromDate", from.toString()); h.put("toDate", to.toString()); h.put("currency", currency);
        h.put("baseTotal", c.base()); h.put("commissionTotal", c.commission()); h.put("skipped", String.join("\n", c.skipped()));
        return engine().create("sd", SdW2.COMMISSION_STMT, h, c.lines(), by);
    }

    public Doc commissionDecide(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("approve".equals(action)) {
            if (by.username().equals(d.createdBy()) && !config.bool(SdW2.CFG_CREDIT_CASE_SELF, null)) throw new PlatformException.Forbidden("The person who built the statement cannot approve it.");
            return d.put("approvedBy", by.username());
        }
        if ("pay".equals(action)) return d.put("paymentRef", Data.str(p, "paymentRef")).put("paidOn", today().toString());
        return d;
    }

    // ---- SD-028 rebates -------------------------------------------------------------------------------------------------------------------------------

    public Doc rebateSave(Doc d) {
        requireOn(SdW2.CFG_REBATE, "Rebate agreements");
        if (LocalDate.parse(Data.str(d.data(), "validTo")).isBefore(LocalDate.parse(Data.str(d.data(), "validFrom")))) throw new PlatformException.Invalid("The agreement ends before it starts.");
        long prev = -1;
        List<Map<String, Object>> tiers = new ArrayList<>(Data.lines(d.data()));
        tiers.sort(Comparator.comparingLong(t -> Data.lng(t, "fromValue")));
        for (Map<String, Object> t : tiers) {
            long from = Data.lng(t, "fromValue"), rate = Data.lng(t, "rateBp");
            if (from < 0 || rate < 0 || rate > 10_000) throw new PlatformException.Invalid("A tier needs a turnover of at least 0 and a rate between 0 and 10000 basis points.");
            if (from == prev) throw new PlatformException.Invalid("Two tiers start at the same turnover.");
            prev = from;
        }
        return d;
    }

    /** Turnover of the customer in the agreement's period up to {@code upTo}: net billed less credit memos, in the agreement currency only. */
    long turnover(Doc a, LocalDate upTo) {
        LocalDate from = LocalDate.parse(Data.str(a.data(), "validFrom")), to = LocalDate.parse(Data.str(a.data(), "validTo"));
        long sum = 0;
        for (Sale s : sales(a.companyCode(), from, upTo.isBefore(to) ? upTo : to, true)) if (a.partnerId().equals(s.customer()) && a.currency().equals(s.currency())) sum += s.net();
        return sum;
    }

    long rebate(Doc a, long turnover) {
        long rate = 0, reached = -1;
        for (Map<String, Object> t : Data.lines(a.data())) if (Data.lng(t, "fromValue") <= turnover && Data.lng(t, "fromValue") > reached) { reached = Data.lng(t, "fromValue"); rate = Data.lng(t, "rateBp"); }
        return turnover > 0 ? pct(turnover, rate) : 0;
    }

    /** Active agreements with the turnover so far and the rebate it earns (the accrual to book, if Finance decides to). */
    public Map<String, Object> rebateAccrual(String company, LocalDate asOf) {
        List<Object> rows = new ArrayList<>();
        long total = 0;
        for (Doc a : sd().list(RecordStore.Query.of(SdW2.REBATE).status("ACTIVE").company(company).limit(5000))) {
            long t = turnover(a, asOf), r = rebate(a, t);
            rows.add(Data.mapOf("agreement", a.number(), "customer", a.partnerId(), "currency", a.currency(), "validFrom", Data.str(a.data(), "validFrom"), "validTo", Data.str(a.data(), "validTo"), "turnover", t, "rebate", r));
            total += r;
        }
        return Data.mapOf("enabled", config.bool(SdW2.CFG_REBATE, null), "asOf", asOf.toString(), "rows", rows, "note", "The rebate is accrued as a figure only; booking it to the ledger needs an accounting decision.");
    }

    public Doc rebateSettle(Doc a, Map<String, Object> p, Principal by) {
        LocalDate end = LocalDate.parse(Data.str(a.data(), "validTo"));
        if (today().isBefore(end) && !Data.bool(p, "early")) throw new PlatformException.Conflict("The agreement runs until " + end + "; tick 'settle before the end date' to settle now.");
        long t = turnover(a, today()), r = rebate(a, t);
        Doc out = a.put("settledAmount", r).put("settledTurnover", t).put("settledOn", today().toString());
        if (r > 0 && config.bool(SdW2.CFG_REBATE_MEMO, null)) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", a.companyCode()); h.put("customer", a.partnerId()); h.put("requestType", "CREDIT"); h.put("docDate", today().toString()); h.put("currency", a.currency()); h.put("refType", "NONE"); h.put("reason", "Rebate agreement " + a.number());
            Doc req = engine().create("sd", SdRevenue.BILLREQ, h, List.of(Data.mapOf("description", "Rebate " + a.number() + " on a turnover of " + t, "amount", r)), by);
            out = out.put("memoRequest", req.number());
        }
        return out;
    }

    // ---- SD-067 export realisation --------------------------------------------------------------------------------------------------------------

    public Doc realisationSave(Doc d, boolean creating) {
        requireOn(SdW2.CFG_REALISATION, "Export realisation tracking");
        long days = config.number(SdW2.CFG_REALISATION_DAYS, null);
        Doc x = d;
        if (creating && Data.str(d.data(), "dueBy") == null && days > 0) x = x.put("dueBy", LocalDate.parse(Data.str(d.data(), "invoiceDate")).plusDays(days).toString());
        if (creating && x.data().get("realised") == null) x = x.put("realised", 0L);
        if (Data.lng(d.data(), "amount") <= 0) throw new PlatformException.Invalid("The invoice amount must be greater than zero.");
        return x;
    }

    @SuppressWarnings("unchecked")
    public Doc realisationRecord(Doc d, String action, Map<String, Object> p) {
        if ("write_off".equals(action)) return d.put("writtenOffReason", Data.str(p, "reason"));
        long amt = Data.lng(p, "amount");
        if (amt <= 0) throw new PlatformException.Invalid("The amount received must be greater than zero.");
        long done = Data.lng(d.data(), "realised") + amt, total = Data.lng(d.data(), "amount");
        if (done > total) throw new PlatformException.Invalid("The receipts (" + done + ") would exceed the invoice amount " + total + ".");
        String line = Data.str(p, "receivedOn") + " " + amt + " certificate " + Data.str(p, "certificate") + (Data.str(p, "bank") == null ? "" : " (" + Data.str(p, "bank") + ")");
        String prev = Data.str(d.data(), "receipts");
        Doc x = d.put("realised", done).put("receipts", prev == null ? line : prev + "\n" + line);
        return done == total ? x.withStatus("REALISED") : x;
    }

    /** Open export invoices with what is still to be realised and whether the realise-by date has passed. */
    public List<Map<String, Object>> realisationReport(String company, LocalDate asOf) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc d : sd().list(RecordStore.Query.of(SdW2.REALISATION).status("OPEN").company(company).limit(20000))) {
            String due = Data.str(d.data(), "dueBy");
            rows.add(Data.mapOf("number", d.number(), "customer", d.partnerId(), "invoice", Data.str(d.data(), "invoice"), "currency", d.currency(), "amount", Data.lng(d.data(), "amount"), "realised", Data.lng(d.data(), "realised"),
                    "open", Data.lng(d.data(), "amount") - Data.lng(d.data(), "realised"), "dueBy", due == null ? "" : due, "overdue", due != null && LocalDate.parse(due).isBefore(asOf)));
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("dueBy"))).thenComparing(r -> String.valueOf(r.get("number"))));
        return rows;
    }

    // ---- SD-019 schedule lines ----------------------------------------------------------------------------------------------------------------------

    /** A schedule belongs to one order; per order line the scheduled quantities never exceed the line (and equal it when sd.schedule.require_full is on); confirmed quantity never exceeds the requested one. */
    public Doc scheduleSave(Doc d, boolean creating) {
        requireOn(SdW2.CFG_SCHEDULE, "Schedule lines");
        Doc so = sd().find(SdDocTypes.ORDER, Data.str(d.data(), "salesOrder")).orElseThrow(() -> new PlatformException.Invalid("Sales order " + Data.str(d.data(), "salesOrder") + " does not exist."));
        if ("CANCELLED".equals(so.status()) || "CLOSED".equals(so.status())) throw new PlatformException.Invalid("Sales order " + so.number() + " is " + so.status() + ".");
        if (creating) for (Doc o : sd().list(RecordStore.Query.of(SdW2.SCHEDULE).data("salesOrder", so.number()).limit(50))) if (!"CANCELLED".equals(o.status())) throw new PlatformException.Conflict("Sales order " + so.number() + " already has the schedule " + o.number() + ".");
        Map<Long, Long> orderQty = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(so.data())) orderQty.put(Data.lng(l, "lineNo"), Data.lng(l, "qtyMilli"));
        Map<Long, Long> sched = new TreeMap<>();
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "soLine"), q = Qty.milli(l, "qty");
            if (!orderQty.containsKey(no)) { errors.add("Sales order " + so.number() + " has no line " + no + "."); continue; }
            if (q <= 0) errors.add("Order line " + no + ": the quantity must be greater than zero.");
            if (l.get("confirmedQty") != null && Qty.milli(l, "confirmedQty") > q) errors.add("Order line " + no + ": the confirmed quantity exceeds the requested one.");
            sched.merge(no, q, Long::sum);
        }
        boolean full = config.bool(SdW2.CFG_SCHEDULE_FULL, null);
        for (Map.Entry<Long, Long> e : sched.entrySet()) if (e.getValue() > orderQty.get(e.getKey())) errors.add("Order line " + e.getKey() + ": " + Qty.text(e.getValue()) + " is scheduled but the line has " + Qty.text(orderQty.get(e.getKey())) + ".");
        if (full) for (Map.Entry<Long, Long> e : orderQty.entrySet()) if (!e.getValue().equals(sched.getOrDefault(e.getKey(), 0L))) errors.add("Order line " + e.getKey() + ": the schedule must cover " + Qty.text(e.getValue()) + " exactly (sd.schedule.require_full is on).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withPartner(so.partnerId()).put("customer", so.partnerId());
    }

    /** Schedule lines of confirmed schedules that fall due by a date and whose cumulative scheduled quantity is not yet delivered. */
    public List<Map<String, Object>> scheduleDue(String company, LocalDate asOf) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc s : sd().list(RecordStore.Query.of(SdW2.SCHEDULE).status("CONFIRMED").company(company).limit(5000))) {
            Doc so = sd().find(SdDocTypes.ORDER, Data.str(s.data(), "salesOrder")).orElse(null);
            if (so == null || "CANCELLED".equals(so.status())) continue;
            Map<Long, Long> delivered = new TreeMap<>();
            for (Map<String, Object> l : Data.lines(so.data())) delivered.put(Data.lng(l, "lineNo"), Data.lng(l, "deliveredMilli"));
            List<Map<String, Object>> lines = new ArrayList<>(Data.lines(s.data()));
            lines.sort(Comparator.<Map<String, Object>, String>comparing(l -> Data.str(l, "date")));
            Map<Long, Long> cum = new TreeMap<>();
            for (Map<String, Object> l : lines) {
                long no = Data.lng(l, "soLine"), q = l.get("confirmedQty") == null ? Qty.milli(l, "qty") : Qty.milli(l, "confirmedQty");
                long upTo = cum.merge(no, q, Long::sum), open = upTo - delivered.getOrDefault(no, 0L);
                if (LocalDate.parse(Data.str(l, "date")).isAfter(asOf) || open <= 0) continue;
                rows.add(Data.mapOf("schedule", s.number(), "salesOrder", so.number(), "customer", so.partnerId(), "line", no, "date", Data.str(l, "date"), "qty", Qty.text(Math.min(q, open)), "daysLate", java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(Data.str(l, "date")), asOf)));
            }
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("date"))).thenComparing(r -> String.valueOf(r.get("schedule"))));
        return rows;
    }
}
