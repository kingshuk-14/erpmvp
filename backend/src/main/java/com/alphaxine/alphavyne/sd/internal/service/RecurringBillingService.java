package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Recurring (subscription) billing (SD-004). A plan fixes customer, lines (service, quantity and price per period), a frequency (monthly, quarterly, half-yearly, annual)
 * and a start and optional end. Periods are billed in advance on their first day; every invoice is a Sales billing document posted to the receivable (the same path as
 * project invoices, kind RECURRING). The schedule is computed, never stored: the only state is the list of periods already billed or skipped, so billing the same plan twice
 * never bills a period twice. Optional escalation raises the price at each 12-month anniversary; a last part period (plan end inside a period) is billed pro rata by days.
 * Tax is entered per period, not calculated (approval A-17).
 */
@Service
public class RecurringBillingService {
    public static final int MAX_PERIODS_PER_RUN = 60;
    private final ProjectBillingApi billing;
    private final Clock clock;

    public RecurringBillingService(ProjectBillingApi billing, Clock clock) { this.billing = billing; this.clock = clock; }

    public record Period(int index, LocalDate from, LocalDate to, long net, long tax, boolean partial) {}

    static int months(String frequency) {
        return switch (frequency == null ? "" : frequency) { case "MONTHLY" -> 1; case "QUARTERLY" -> 3; case "HALF_YEARLY" -> 6; case "ANNUAL" -> 12; default -> throw new PlatformException.Invalid("Unknown frequency " + frequency + "."); };
    }

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String freq = Data.str(d.data(), "frequency");
        try { months(freq); } catch (PlatformException.Invalid e) { errors.add(e.getMessage()); }
        LocalDate start = LocalDate.parse(Data.str(d.data(), "startDate"));
        String end = Data.str(d.data(), "endDate");
        if (end != null && !end.isBlank() && LocalDate.parse(end).isBefore(start)) errors.add("The end date is before the start date.");
        if (d.data().get("escalationBp") != null && Data.lng(d.data(), "escalationBp") < 0) errors.add("The price increase cannot be negative.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("Add at least one line.");
        long total = 0;
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "lineNo"), q = Qty.milli(l, "qty"), price = Data.lng(l, "unitPrice");
            if (q <= 0) errors.add("Line " + no + ": the quantity must be greater than zero.");
            if (price < 0) errors.add("Line " + no + ": the price cannot be negative.");
            if (l.get("taxAmount") != null && Data.lng(l, "taxAmount") < 0) errors.add("Line " + no + ": the tax cannot be negative.");
            l.put("qtyMilli", q);
            total += Qty.value(q, price);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("periodAmount", total);
        if (m.get("periods") == null) m.put("periods", new ArrayList<Object>());
        return d.withData(m).withAmount(total);
    }

    /** All periods of the plan whose first day is on or before {@code asOf} (and on or before the end date), with their price. */
    public List<Period> schedule(Doc s, LocalDate asOf) {
        int step = months(Data.str(s.data(), "frequency"));
        LocalDate start = LocalDate.parse(Data.str(s.data(), "startDate"));
        String endText = Data.str(s.data(), "endDate");
        LocalDate end = endText == null || endText.isBlank() ? null : LocalDate.parse(endText);
        long bp = s.data().get("escalationBp") == null ? 0 : Data.lng(s.data(), "escalationBp");
        List<Period> out = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            LocalDate from = start.plusMonths((long) i * step);
            if (from.isAfter(asOf) || (end != null && from.isAfter(end))) break;
            LocalDate to = start.plusMonths((long) (i + 1) * step).minusDays(1);
            int years = (i * step) / 12;
            long net = 0, tax = 0;
            for (Map<String, Object> l : Data.lines(s.data())) {
                long price = escalate(Data.lng(l, "unitPrice"), bp, years);
                net += Qty.value(Qty.milli(l, "qty"), price);
                tax += l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
            }
            boolean partial = end != null && end.isBefore(to);
            if (partial) {
                BigDecimal f = BigDecimal.valueOf(ChronoUnit.DAYS.between(from, end) + 1).divide(BigDecimal.valueOf(ChronoUnit.DAYS.between(from, to) + 1), 12, RoundingMode.HALF_UP);
                net = BigDecimal.valueOf(net).multiply(f).setScale(0, RoundingMode.HALF_UP).longValueExact();
                tax = BigDecimal.valueOf(tax).multiply(f).setScale(0, RoundingMode.HALF_UP).longValueExact();
                to = end;
            }
            out.add(new Period(i, from, to, net, tax, partial));
        }
        return out;
    }

    static long escalate(long price, long bp, int years) {
        if (bp == 0 || years == 0) return price;
        BigDecimal factor = BigDecimal.valueOf(10_000 + bp).divide(BigDecimal.valueOf(10_000), 12, RoundingMode.HALF_UP).pow(years);
        return BigDecimal.valueOf(price).multiply(factor).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> periods(Doc s) {
        Object p = s.data().get("periods");
        List<Map<String, Object>> out = new ArrayList<>();
        if (p instanceof List<?> l) for (Object o : l) out.add(new LinkedHashMap<>((Map<String, Object>) o));
        return out;
    }

    /** Periods due on {@code asOf} that are neither billed nor skipped. */
    public List<Period> due(Doc s, LocalDate asOf) {
        java.util.Set<Long> done = new java.util.HashSet<>();
        for (Map<String, Object> p : periods(s)) done.add(Data.lng(p, "index"));
        List<Period> out = new ArrayList<>();
        for (Period p : schedule(s, asOf)) if (!done.contains((long) p.index())) out.add(p);
        return out;
    }

    public Doc onTransition(Doc s, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "bill_due": case "bill_final": return billDue(s, params, by);
            case "resume": {
                String skip = Data.str(params, "skipThrough");
                if (skip == null || skip.isBlank()) return s;
                List<Map<String, Object>> done = periods(s);
                for (Period p : due(s, LocalDate.parse(skip))) done.add(Data.mapOf("index", p.index(), "from", p.from().toString(), "to", p.to().toString(), "status", "SKIPPED", "net", 0L, "tax", 0L));
                return s.put("periods", done);
            }
            case "end": {
                LocalDate end = LocalDate.parse(Data.str(params, "endDate"));
                if (end.isBefore(LocalDate.parse(Data.str(s.data(), "startDate")))) throw new PlatformException.Invalid("The end date is before the start date.");
                for (Map<String, Object> p : periods(s)) if ("BILLED".equals(Data.str(p, "status")) && LocalDate.parse(Data.str(p, "from")).isAfter(end)) throw new PlatformException.Invalid("Period " + (Data.lng(p, "index") + 1) + " starting " + Data.str(p, "from") + " is already invoiced; reverse that invoice first or choose a later end date.");
                return s.put("endDate", end.toString());
            }
            case "cancel": {
                if (periods(s).stream().anyMatch(p -> "BILLED".equals(Data.str(p, "status")))) throw new PlatformException.Invalid("Plan " + s.number() + " already has invoices; end it instead of cancelling it.");
                return s.put("cancelReason", Data.str(params, "reason"));
            }
            case "suspend": return s.put("suspendReason", Data.str(params, "reason"));
            default: return s;
        }
    }

    private Doc billDue(Doc s, Map<String, Object> params, Principal by) {
        String asOfText = Data.str(params, "asOf");
        LocalDate asOf = asOfText == null || asOfText.isBlank() ? LocalDate.now(clock) : LocalDate.parse(asOfText);
        List<Period> due = due(s, asOf);
        if (due.isEmpty()) throw new PlatformException.Invalid("Nothing is due on " + asOf + " for plan " + s.number() + ".");
        if (due.size() > MAX_PERIODS_PER_RUN) throw new PlatformException.Invalid(due.size() + " periods are due; bill up to an earlier date first (at most " + MAX_PERIODS_PER_RUN + " per run).");
        List<Map<String, Object>> done = periods(s);
        String ref = Data.str(s.data(), "reference");
        for (Period p : due) {
            if (p.net() <= 0) { done.add(Data.mapOf("index", p.index(), "from", p.from().toString(), "to", p.to().toString(), "status", "SKIPPED", "net", 0L, "tax", 0L)); continue; }
            String text = "Recurring " + s.number() + " " + p.from() + " to " + p.to();
            ProjectBillingApi.Issued i = billing.issue(new ProjectBillingApi.Invoice(s.companyCode(), p.from(), s.currency(), s.partnerId(), p.net(), p.tax(), "", s.number(), "RECURRING", ref == null || ref.isBlank() ? s.number() : ref, text), by);
            done.add(Data.mapOf("index", p.index(), "from", p.from().toString(), "to", p.to().toString(), "status", "BILLED", "net", p.net(), "tax", p.tax(), "partial", p.partial(), "invoice", i.number(), "fiNumber", i.fiNumber()));
        }
        done.sort((a, b) -> Long.compare(Data.lng(a, "index"), Data.lng(b, "index")));
        return s.put("periods", done).put("billedThrough", done.stream().filter(p -> "BILLED".equals(Data.str(p, "status"))).map(p -> Data.str(p, "to")).max(String::compareTo).orElse(""));
    }
}
