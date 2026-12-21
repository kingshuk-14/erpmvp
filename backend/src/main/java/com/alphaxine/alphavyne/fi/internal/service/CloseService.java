package com.alphaxine.alphavyne.fi.internal.service;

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
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Period-end close (FI-007): a checklist per company and period built from configured task templates (reference CLOSE_TASK; a small default set when none is
 * configured), automatic checks against the ledger, recurring accrual / deferral journals from templates (reference ACCRUAL_TEMPLATE, optionally reversed on the
 * first day of the next period, one run per period), manual tasks signed off by the person, closing the period only when every task is done, and analytics of
 * how long closes took. Nothing here is statutory: tasks, accounts and amounts are the customer's configuration.
 */
@Service
public class CloseService {
    public static final String CHECK_BALANCED = "TRIAL_BALANCE_BALANCED", CHECK_RECON = "SUBLEDGER_RECONCILED", CHECK_NO_DRAFTS = "NO_PARKED_JOURNALS", CHECK_FX = "FX_REVALUED", CHECK_DEPRECIATION = "DEPRECIATION_POSTED";
    private final RecordStores stores;
    private final LedgerService ledger;
    private final LedgerStore store;
    private final SubledgerService subledger;
    private final RevaluationService revaluation;
    private final ReportService reports;
    private final Clock clock;
    private final AccrualEngine accrualEngine;
    private final List<com.alphaxine.alphavyne.fi.api.CloseCheckProvider> providers;

    public CloseService(RecordStores stores, LedgerService ledger, LedgerStore store, SubledgerService subledger, RevaluationService revaluation, ReportService reports, Clock clock) { this(stores, ledger, store, subledger, revaluation, reports, clock, null, List.of()); }

    public CloseService(RecordStores stores, LedgerService ledger, LedgerStore store, SubledgerService subledger, RevaluationService revaluation, ReportService reports, Clock clock, AccrualEngine accrualEngine) { this(stores, ledger, store, subledger, revaluation, reports, clock, accrualEngine, List.of()); }

    @org.springframework.beans.factory.annotation.Autowired
    public CloseService(RecordStores stores, LedgerService ledger, LedgerStore store, SubledgerService subledger, RevaluationService revaluation, ReportService reports, Clock clock, AccrualEngine accrualEngine,
                        List<com.alphaxine.alphavyne.fi.api.CloseCheckProvider> providers) {
        this.providers = providers == null ? List.of() : providers;
        this.accrualEngine = accrualEngine;
        this.stores = stores;
        this.ledger = ledger;
        this.store = store;
        this.subledger = subledger;
        this.revaluation = revaluation;
        this.reports = reports;
        this.clock = clock;
    }

    private RecordStore fi() { return stores.of("fi"); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.SECONDS); }

    Doc beforeSave(Doc d) {
        String company = d.companyCode(), period = Data.str(d.data(), "period");
        try { YearMonth.parse(period); } catch (Exception e) { throw new PlatformException.Invalid("Period must be YYYY-MM."); }
        ledger.requireCompany(company);
        for (Doc o : fi().list(RecordStore.Query.of(FiDocTypes.CLOSERUN).company(company).data("period", period).limit(50)))
            if (!o.number().equals(d.number()) && !"CANCELLED".equals(o.status())) throw new PlatformException.Conflict("Close checklist " + o.number() + " already exists for " + company + " " + period + ".");
        return d;
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "start" -> start(d);
            case "checks" -> checks(d);
            case "accruals" -> accruals(d, by);
            case "signoff" -> signoff(d, params, by);
            case "close" -> close(d, by);
            default -> d;
        };
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> tasks(Doc d) {
        Object o = d.data().get("tasks");
        List<Map<String, Object>> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) out.add(new LinkedHashMap<>((Map<String, Object>) x));
        return out;
    }

    private Doc start(Doc d) {
        List<Map<String, Object>> tasks = new ArrayList<>();
        List<Doc> templates = new ArrayList<>();
        for (Doc t : fi().list(RecordStore.Query.of("ref." + FiDocTypes.CLOSE_TASK).limit(500))) {
            String c = Data.str(t.data(), "companyCode");
            if (t.status().equals("ACTIVE") && (c == null || c.isBlank() || c.equals("*") || c.equals(d.companyCode()))) templates.add(t);
        }
        templates.sort(java.util.Comparator.comparingLong((Doc t) -> t.data().get("sequence") == null ? 0 : Data.lng(t.data(), "sequence")).thenComparing(Doc::number));
        if (templates.isEmpty()) {
            task(tasks, "Trial balance balances", "AUTO", CHECK_BALANCED, null);
            task(tasks, "Sub-ledgers agree with the general ledger", "AUTO", CHECK_RECON, null);
            task(tasks, "No parked journal waits for a second person", "AUTO", CHECK_NO_DRAFTS, null);
            task(tasks, "Review accruals and open items", "MANUAL", null, null);
        } else {
            for (Doc t : templates) task(tasks, Data.str(t.data(), "name"), Data.str(t.data(), "kind"), Data.str(t.data(), "check"), Data.str(t.data(), "owner"));
        }
        return d.put("tasks", tasks).put("startedAt", now().toString());
    }

    private static void task(List<Map<String, Object>> tasks, String name, String kind, String check, String owner) {
        tasks.add(Data.mapOf("no", (long) tasks.size() + 1, "name", name, "kind", kind == null ? "MANUAL" : kind, "check", check, "owner", owner, "status", "OPEN", "message", ""));
    }

    private Doc checks(Doc d) {
        String company = d.companyCode();
        YearMonth ym = YearMonth.parse(Data.str(d.data(), "period"));
        LocalDate end = ym.atEndOfMonth();
        List<Map<String, Object>> tasks = tasks(d);
        for (Map<String, Object> t : tasks) {
            if (!"AUTO".equals(Data.str(t, "kind")) || "SKIPPED".equals(Data.str(t, "status"))) continue;
            String[] r = evaluate(Data.str(t, "check"), company, ym, end);
            t.put("status", r[0]);
            t.put("message", r[1]);
            if (r[0].equals("DONE")) { t.put("doneBy", "system"); t.put("doneAt", now().toString()); }
        }
        return d.put("tasks", tasks).put("checkedAt", now().toString());
    }

    private String[] evaluate(String check, String company, YearMonth ym, LocalDate end) {
        if (check == null) return new String[] {"FAILED", "No check is configured for this automatic task."};
        switch (check) {
            case CHECK_BALANCED -> {
                var tb = reports.trialBalance(company, Ledger.IND_AS, null, end, false);
                return tb.balanced() ? new String[] {"DONE", "Debits equal credits up to " + end + "."} : new String[] {"FAILED", "Trial balance is out of balance by " + (tb.totalDebit() - tb.totalCredit()) + "."};
            }
            case CHECK_RECON -> {
                long bad = subledger.reconciliation(company).stream().filter(r -> r.difference() != 0).count();
                return bad == 0 ? new String[] {"DONE", "Every reconciliation account agrees with its sub-ledger."} : new String[] {"FAILED", bad + " reconciliation account(s) differ from the sub-ledger."};
            }
            case CHECK_NO_DRAFTS -> {
                long open = fi().list(RecordStore.Query.of(FiDocTypes.PARKJV).company(company).status("DRAFT").limit(1000)).stream().filter(p -> Data.str(p.data(), "postingDate") != null && Data.str(p.data(), "postingDate").startsWith(ym.toString())).count();
                return open == 0 ? new String[] {"DONE", "No parked journal of the period is waiting."} : new String[] {"FAILED", open + " parked journal(s) of the period are still waiting for a second person."};
            }
            case CHECK_FX -> {
                var p = revaluation.preview(company, end);
                return p.arDifference() == 0 && p.apDifference() == 0 ? new String[] {"DONE", "No open foreign-currency item changes in value at " + end + "."}
                        : new String[] {"FAILED", "Open foreign-currency items differ by AR " + p.arDifference() + " / AP " + p.apDifference() + " at " + end + "; run the revaluation."};
            }
            case CHECK_DEPRECIATION -> {
                boolean posted = fi().list(RecordStore.Query.of(FiDocTypes.DEPRUN).company(company).status("POSTED").limit(1000)).stream().anyMatch(r -> ym.toString().equals(Data.str(r.data(), "period")));
                return posted ? new String[] {"DONE", "A depreciation run is posted for the period."} : new String[] {"FAILED", "No posted depreciation run for " + ym + "."};
            }
            default -> {
                for (com.alphaxine.alphavyne.fi.api.CloseCheckProvider p : providers) {
                    if (!check.equals(p.check())) continue;
                    try { var r = p.evaluate(company, ym); return new String[] {r.done() ? "DONE" : "FAILED", r.message()}; }
                    catch (RuntimeException e) { return new String[] {"FAILED", "The check " + check + " could not be evaluated: " + e.getMessage()}; }
                }
                return new String[] {"FAILED", "Unknown check " + check + "."};
            }
        }
    }

    /** Posts every active accrual / deferral template of the company dated the last day of the period; reverses where asked on the first day of the next period (if open). */
    private Doc accruals(Doc d, Principal by) {
        if (d.data().get("accruals") != null) throw new PlatformException.Conflict("The accrual journals of this period were already posted (" + ((List<?>) d.data().get("accruals")).size() + ").");
        String company = d.companyCode();
        YearMonth ym = YearMonth.parse(Data.str(d.data(), "period"));
        if (accrualEngine != null && accrualEngine.enabled()) {
            List<Map<String, Object>> res = accrualEngine.run(company, ym, by.username(), "CLOSE-" + d.number());
            if (res.stream().noneMatch(r -> "POSTED".equals(r.get("status")) || "ALREADY_POSTED".equals(r.get("status")))) throw new PlatformException.Invalid("No active accrual or deferral template is due for company " + company + " in " + ym + (res.isEmpty() ? "" : " (" + res.size() + " skipped: " + res.stream().map(r -> String.valueOf(r.get("reason"))).reduce((a, b) -> a + " " + b).orElse("") + ")") + ".");
            return d.put("accruals", res);
        }
        LocalDate end = ym.atEndOfMonth(), next = end.plusDays(1);
        FiscalPeriod np = store.periods(company).stream().filter(x -> x.id().equals(FiscalCalendar.periodIdOf(next))).findFirst().orElse(null);
        List<Map<String, Object>> done = new ArrayList<>();
        for (Doc t : fi().list(RecordStore.Query.of("ref." + FiDocTypes.ACCRUAL_TEMPLATE).limit(500))) {
            String c = Data.str(t.data(), "companyCode");
            if (!t.status().equals("ACTIVE") || !(c == null || c.isBlank() || c.equals("*") || c.equals(company))) continue;
            long amount = Data.lng(t.data(), "amount");
            if (amount <= 0) throw new PlatformException.Invalid("Accrual template " + t.number() + " needs an amount above zero.");
            var e = ledger.postFromModule(new Draft(company, end, EntryType.ADJUSTING, EntryScope.ALL, (Data.str(t.data(), "narration") == null ? Data.str(t.data(), "name") : Data.str(t.data(), "narration")) + " (" + ym + ")",
                    "CLOSE-" + d.number() + "-" + t.number(), List.of(new Draft.DraftLine(Data.str(t.data(), "debitAccount"), amount, null, t.number()), new Draft.DraftLine(Data.str(t.data(), "creditAccount"), null, amount, t.number())), null), by.username());
            String reversal = null;
            if ("YES".equals(Data.str(t.data(), "autoReverse"))) {
                if (np != null && np.status() == PeriodStatus.OPEN) reversal = ledger.reverse(company, e.number(), next, "Automatic reversal of accrual " + t.number() + " for " + ym, by.username()).number();
                else reversal = "NOT_POSTED: the next period is not open";
            }
            done.add(Data.mapOf("template", t.number(), "entry", e.number(), "amount", amount, "reversal", reversal));
        }
        if (done.isEmpty()) throw new PlatformException.Invalid("No active accrual or deferral template applies to company " + company + " (Admin Console, Accrual templates).");
        return d.put("accruals", done);
    }

    private Doc signoff(Doc d, Map<String, Object> params, Principal by) {
        long no = Data.lng(params, "task");
        List<Map<String, Object>> tasks = tasks(d);
        for (Map<String, Object> t : tasks) {
            if (Data.lng(t, "no") != no) continue;
            if ("AUTO".equals(Data.str(t, "kind"))) throw new PlatformException.Invalid("Task " + no + " is an automatic check; run the checks instead.");
            if (Data.str(t, "owner") != null && !Data.str(t, "owner").isBlank() && !Data.str(t, "owner").equals(by.username()) && !by.has(FiDocTypes.CLOSERUN_OVERRIDE))
                throw new PlatformException.Forbidden("Task " + no + " belongs to " + Data.str(t, "owner") + "; only the owner or a holder of " + FiDocTypes.CLOSERUN_OVERRIDE + " signs it off.");
            String how = Data.str(params, "result") == null ? "DONE" : Data.str(params, "result");
            if (!how.equals("DONE") && !how.equals("SKIPPED")) throw new PlatformException.Invalid("Result must be DONE or SKIPPED.");
            if (how.equals("SKIPPED") && (Data.str(params, "note") == null || Data.str(params, "note").isBlank())) throw new PlatformException.Invalid("A reason is required to skip a task.");
            t.put("status", how); t.put("doneBy", by.username()); t.put("doneAt", now().toString()); t.put("message", Data.str(params, "note") == null ? "" : Data.str(params, "note"));
            return d.put("tasks", tasks);
        }
        throw new PlatformException.Invalid("The checklist has no task " + no + ".");
    }

    private Doc close(Doc d, Principal by) {
        List<String> open = new ArrayList<>();
        for (Map<String, Object> t : tasks(d)) if (!List.of("DONE", "SKIPPED").contains(Data.str(t, "status"))) open.add("#" + Data.lng(t, "no") + " " + Data.str(t, "name") + " (" + Data.str(t, "status") + ")");
        if (!open.isEmpty()) throw new PlatformException.Conflict("The period cannot be closed: " + open.size() + " task(s) are not done: " + String.join("; ", open));
        String period = Data.str(d.data(), "period");
        ledger.setPeriodStatus(d.companyCode(), period, PeriodStatus.CLOSED, by.username());
        Instant started = Instant.parse(Data.str(d.data(), "startedAt"));
        long minutes = Duration.between(started, now()).toMinutes();
        return d.put("closedAt", now().toString()).put("closedBy", by.username()).put("durationMinutes", minutes);
    }

    public record TaskStat(String name, long runs, long skipped) {}

    public record Analytics(String company, long closedRuns, long openRuns, double averageMinutes, long longestMinutes, List<TaskStat> tasks) {}

    /** How long closes of this company took and which tasks were skipped most. */
    public Analytics analytics(String company) {
        long closed = 0, open = 0, sum = 0, longest = 0;
        Map<String, long[]> perTask = new LinkedHashMap<>();
        for (Doc d : fi().list(RecordStore.Query.of(FiDocTypes.CLOSERUN).company(company).limit(5000))) {
            if (d.status().equals("CLOSED")) {
                closed++;
                long m = Data.lng(d.data(), "durationMinutes");
                sum += m;
                longest = Math.max(longest, m);
                for (Map<String, Object> t : tasks(d)) {
                    long[] s = perTask.computeIfAbsent(Data.str(t, "name"), k -> new long[2]);
                    s[0]++;
                    if ("SKIPPED".equals(Data.str(t, "status"))) s[1]++;
                }
            } else if (d.status().equals("IN_PROGRESS") || d.status().equals("DRAFT")) open++;
        }
        List<TaskStat> stats = new ArrayList<>();
        perTask.forEach((k, v) -> stats.add(new TaskStat(k, v[0], v[1])));
        return new Analytics(company, closed, open, closed == 0 ? 0 : (double) sum / closed, longest, stats);
    }
}
