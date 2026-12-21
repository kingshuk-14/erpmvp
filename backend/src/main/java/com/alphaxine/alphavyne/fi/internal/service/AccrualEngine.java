package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * FI-025 and FI-026: recurring entries, accruals and deferrals from templates (reference ACCRUAL_TEMPLATE) with an interval, a first and a last period, an amount that is fixed, a percentage of the net movement of
 * a base account, or a total spread over the runs, a cost object tag (cost centre, project) written on the journal, automatic reversal, and a stand-alone run per period outside the close checklist.
 * Each template posts at most once per period (an internal record keyed template and period makes a rerun harmless), every journal is an ordinary adjusting entry through the ledger, and a template whose
 * amount cannot be determined is reported as skipped with the reason and never posts a guess. Everything here is behind fi.accrual.engine_enabled (off by default: the close then posts the templates
 * exactly as before); no amount, account or rate is shipped.
 */
@Service
public class AccrualEngine {
    public static final String POSTING = "ACCRUAL_POSTING";
    private final RecordStores stores;
    private final LedgerService ledger;
    private final LedgerStore store;
    private final ReportService reports;
    private final ConfigApi config;
    private final Clock clock;

    public AccrualEngine(RecordStores stores, LedgerService ledger, LedgerStore store, ReportService reports, ConfigApi config, Clock clock) {
        this.stores = stores; this.ledger = ledger; this.store = store; this.reports = reports; this.config = config; this.clock = clock;
    }

    private RecordStore fi() { return stores.of("fi"); }

    public boolean enabled() { return config.bool(FiA1.CFG_ACCRUAL_ENGINE, "*"); }

    static int months(String interval) {
        if (interval == null) return 1;
        return switch (interval) { case "QUARTERLY" -> 3; case "HALF_YEARLY" -> 6; case "YEARLY" -> 12; default -> 1; };
    }

    private static YearMonth ym(String s) {
        try { return s == null ? null : YearMonth.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("'" + s + "' is not a period (use 2026-04)."); }
    }

    /** The periods in which the template runs: from its first period, every interval, up to its last period. A template without a first period runs in every period of the interval counted from the period asked for. */
    static boolean dueIn(Doc t, YearMonth p) {
        YearMonth first = ym(Data.str(t.data(), "firstPeriod")), last = ym(Data.str(t.data(), "lastPeriod"));
        if (first != null && p.isBefore(first)) return false;
        if (last != null && p.isAfter(last)) return false;
        if (first == null) return true;
        long between = java.time.temporal.ChronoUnit.MONTHS.between(first, p);
        return between % months(Data.str(t.data(), "interval")) == 0;
    }

    private List<Doc> templates(String company) {
        List<Doc> out = new ArrayList<>();
        for (Doc t : fi().list(RecordStore.Query.of("ref." + FiDocTypes.ACCRUAL_TEMPLATE).limit(1000))) {
            String c = Data.str(t.data(), "companyCode");
            if ("ACTIVE".equals(t.status()) && (c == null || c.isBlank() || c.equals("*") || c.equals(company))) out.add(t);
        }
        return out;
    }

    public record Due(String template, String name, String kind, String costObject, long amount, String skipped, boolean alreadyPosted) {}

    private long netMovement(String company, String account, YearMonth p) {
        for (ReportService.TrialBalanceRow r : reports.trialBalance(company, Ledger.IND_AS, p.atDay(1), p.atEndOfMonth(), false).rows()) if (r.code().equals(account)) return r.debit() - r.credit();
        return 0;
    }

    /** The amount a template posts in a period, or the reason it cannot be determined. Amount 0 with a reason = skipped. */
    private Due compute(String company, Doc t, YearMonth p) {
        String method = Data.str(t.data(), "method") == null ? "FIXED" : Data.str(t.data(), "method");
        boolean done = fi().find(POSTING, t.number() + "-" + p) .isPresent();
        String name = Data.str(t.data(), "name"), kind = Data.str(t.data(), "kind"), obj = Data.str(t.data(), "costObject");
        long amount; String why = null;
        switch (method) {
            case "PERCENT_OF_ACCOUNT" -> {
                long base = netMovement(company, Data.str(t.data(), "basisAccount"), p);
                amount = BigDecimal.valueOf(Math.abs(base)).multiply(BigDecimal.valueOf(Data.lng(t.data(), "percentBp"))).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact();
                if (amount <= 0) why = "The base account " + Data.str(t.data(), "basisAccount") + " has no movement in " + p + ", so there is nothing to accrue.";
            }
            case "SPREAD" -> {
                YearMonth first = ym(Data.str(t.data(), "firstPeriod")), last = ym(Data.str(t.data(), "lastPeriod"));
                int step = months(Data.str(t.data(), "interval"));
                long runs = java.time.temporal.ChronoUnit.MONTHS.between(first, last) / step + 1, index = java.time.temporal.ChronoUnit.MONTHS.between(first, p) / step;
                long total = Data.lng(t.data(), "totalAmount"), each = total / runs;
                amount = index == runs - 1 ? total - each * (runs - 1) : each;
                if (amount <= 0) why = "The total is too small to spread over " + runs + " runs.";
            }
            default -> { amount = Data.lng(t.data(), "amount"); if (amount <= 0) why = "The template has no amount."; }
        }
        return new Due(t.number(), name, kind, obj, why == null ? amount : 0, why, done);
    }

    /** What a run of the period would post: the templates that are due, their amounts, the ones skipped with the reason, and the ones already posted. Writes nothing. */
    public List<Due> due(String company, YearMonth p) {
        List<Due> out = new ArrayList<>();
        for (Doc t : templates(company)) if (dueIn(t, p)) out.add(compute(company, t, p));
        return out;
    }

    /** Posts every due template of the period dated the last day of it; reverses on the first day of the next period where asked (if that period is open). Templates already posted for the period are left alone. */
    @Transactional
    public List<Map<String, Object>> run(String company, YearMonth p, String user, String source) {
        LocalDate end = p.atEndOfMonth(), next = end.plusDays(1);
        FiscalPeriod np = store.periods(company).stream().filter(x -> x.id().equals(FiscalCalendar.periodIdOf(next))).findFirst().orElse(null);
        List<Map<String, Object>> results = new ArrayList<>();
        for (Doc t : templates(company)) {
            if (!dueIn(t, p)) continue;
            Due d = compute(company, t, p);
            if (d.alreadyPosted()) { results.add(Data.mapOf("template", t.number(), "status", "ALREADY_POSTED", "amount", 0L)); continue; }
            if (d.skipped() != null) { results.add(Data.mapOf("template", t.number(), "status", "SKIPPED", "reason", d.skipped(), "amount", 0L)); continue; }
            String memo = t.number() + (d.costObject() == null ? "" : " | " + d.costObject());
            String narr = (Data.str(t.data(), "narration") == null ? d.name() : Data.str(t.data(), "narration")) + " (" + p + ")" + (d.costObject() == null ? "" : " [" + d.costObject() + "]");
            var e = ledger.postFromModule(new Draft(company, end, EntryType.ADJUSTING, EntryScope.ALL, narr, source + "-" + t.number(),
                    List.of(new Draft.DraftLine(Data.str(t.data(), "debitAccount"), d.amount(), null, memo), new Draft.DraftLine(Data.str(t.data(), "creditAccount"), null, d.amount(), memo)), null), user);
            String reversal = null;
            if ("YES".equals(Data.str(t.data(), "autoReverse"))) {
                if (np != null && np.status() == PeriodStatus.OPEN) reversal = ledger.reverse(company, e.number(), next, "Automatic reversal of accrual " + t.number() + " for " + p, user).number();
                else reversal = "NOT_POSTED: the next period is not open";
            }
            Map<String, Object> m = Data.mapOf("template", t.number(), "period", p.toString(), "entry", e.number(), "amount", d.amount(), "costObject", d.costObject(), "kind", d.kind(), "reversal", reversal, "source", source);
            Instant at = Instant.now(clock);
            fi().insert(new Doc(0, POSTING, t.number() + "-" + p, company, "ACTIVE", null, end, null, d.amount(), m, user, at, user, at, 0));
            Map<String, Object> r = new LinkedHashMap<>(m); r.put("status", "POSTED");
            results.add(r);
        }
        return results;
    }

    /** Accruals and provisions by object (cost centre, project): what was posted per object and kind over a period range, with the entry numbers. Read-only. */
    public Map<String, Object> reportByObject(String company, YearMonth from, YearMonth to, String object) {
        Map<String, long[]> byObject = new TreeMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc d : fi().list(RecordStore.Query.of(POSTING).company(company).limit(50_000))) {
            YearMonth p = YearMonth.parse(Data.str(d.data(), "period"));
            if ((from != null && p.isBefore(from)) || (to != null && p.isAfter(to))) continue;
            String o = Data.str(d.data(), "costObject") == null ? "(no object)" : Data.str(d.data(), "costObject");
            if (object != null && !object.isBlank() && !object.equals(o)) continue;
            byObject.computeIfAbsent(o, k -> new long[1])[0] += d.amount();
            rows.add(Data.mapOf("period", p.toString(), "costObject", o, "template", Data.str(d.data(), "template"), "kind", Data.str(d.data(), "kind"), "entry", Data.str(d.data(), "entry"), "amount", d.amount(), "reversal", Data.str(d.data(), "reversal")));
        }
        rows.sort(java.util.Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("costObject"))).thenComparing(r -> String.valueOf(r.get("period"))));
        List<Map<String, Object>> totals = new ArrayList<>();
        byObject.forEach((k, v) -> totals.add(Data.mapOf("costObject", k, "amount", v[0])));
        return Data.mapOf("companyCode", company, "rows", rows, "byObject", totals, "total", byObject.values().stream().mapToLong(v -> v[0]).sum());
    }
}
