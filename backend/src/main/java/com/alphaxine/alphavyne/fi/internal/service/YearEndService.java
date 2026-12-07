package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalYearClose;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fiscal-year close for one company:
 *  1. P&L accounts are closed to the company's retained-earnings account with CLOSING entries dated the last day of the year,
 *     one per ledger scope (ALL, IND_AS, US_GAAP) so each reporting ledger's own profit is carried (scope-specific adjusting entries
 *     differ between Ind AS and US GAAP).
 *  2. All twelve periods are closed, for good (a database trigger refuses to reopen them).
 *  3. The balance-sheet position at year end is stored as the carry-forward (the next year's opening balances) for both ledgers.
 * Balance-sheet balances need no re-posting: the ledger is cumulative, so the opening balance of the next year IS this year's closing balance.
 */
@Service
public class YearEndService {
    public record PlanLine(String account, String accountName, long debit, long credit) {}

    public record Plan(String scope, long profit, List<PlanLine> lines) {}

    public record Preview(String companyCode, int fy, String from, String to, List<String> blockers, List<Plan> plans) {}

    public record Result(String companyCode, int fy, List<String> closingEntries, List<Plan> plans, int carriedForwardRows) {}

    private final LedgerStore store;
    private final LedgerService ledger;
    private final Clock clock;

    public YearEndService(LedgerStore store, LedgerService ledger, Clock clock) {
        this.store = store;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Preview preview(String company, int fy) {
        Company co = ledger.requireCompany(company);
        return new Preview(company, fy, FiscalCalendar.firstDay(fy, co.fyStartMonth()).toString(),
                FiscalCalendar.lastDay(fy, co.fyStartMonth()).toString(), blockers(co, fy), plans(co, fy));
    }

    private List<String> blockers(Company co, int fy) {
        List<String> b = new ArrayList<>();
        List<FiscalPeriod> periods = store.periods(co.code());
        List<FiscalPeriod> mine = periods.stream().filter(p -> p.fy() == fy).toList();
        List<FiscalYearClose> closes = store.closes(co.code());
        if (mine.size() != 12) b.add("Fiscal year " + FiscalCalendar.fyShort(fy, co.fyStartMonth()) + " does not exist for company code " + co.code() + ".");
        if (closes.stream().anyMatch(c -> c.fy() == fy)) b.add("Fiscal year " + FiscalCalendar.fyShort(fy, co.fyStartMonth()) + " is already closed.");
        boolean earlierOpen = periods.stream().anyMatch(p -> p.fy() < fy) && closes.stream().noneMatch(c -> c.fy() == fy - 1);
        if (earlierOpen) b.add("Close fiscal year " + FiscalCalendar.fyShort(fy - 1, co.fyStartMonth()) + " first.");
        if (mine.size() == 12) {
            String last = YearMonth.of(fy, co.fyStartMonth()).plusMonths(11).toString();
            FiscalPeriod lp = mine.stream().filter(p -> p.id().equals(last)).findFirst().orElse(null);
            if (lp == null || lp.status() != PeriodStatus.OPEN) b.add("The last period " + last + " must be open: the closing entries are posted into it.");
        }
        Account re = store.accounts().stream().filter(a -> a.code().equals(co.retainedEarningsAccount())).findFirst().orElse(null);
        if (re == null || re.group() || !re.active() || !store.assignedAccounts(co.code()).contains(re.code())) {
            b.add("Retained-earnings account " + co.retainedEarningsAccount() + " is missing, inactive or not assigned to the company code.");
        }
        return b;
    }

    private List<Plan> plans(Company co, int fy) {
        LocalDate from = FiscalCalendar.firstDay(fy, co.fyStartMonth());
        LocalDate to = FiscalCalendar.lastDay(fy, co.fyStartMonth());
        Map<String, Account> accounts = new LinkedHashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        List<Plan> out = new ArrayList<>();
        for (EntryScope scope : EntryScope.values()) {
            Map<String, LedgerStore.Balance> bal = new TreeMap<>(store.scopeBalances(co.code(), scope, from, to));
            List<PlanLine> lines = new ArrayList<>();
            long netDebitMinusCredit = 0;   // over the P&L accounts
            for (var e : bal.entrySet()) {
                Account a = accounts.get(e.getKey());
                if (a == null || (a.type() != AccountType.INCOME && a.type() != AccountType.EXPENSE)) continue;
                long net = e.getValue().debit() - e.getValue().credit();
                if (net == 0) continue;
                netDebitMinusCredit += net;
                lines.add(net > 0 ? new PlanLine(a.code(), a.name(), 0, net) : new PlanLine(a.code(), a.name(), -net, 0));
            }
            if (lines.isEmpty()) continue;
            String re = co.retainedEarningsAccount();
            String reName = accounts.containsKey(re) ? accounts.get(re).name() : re;
            if (netDebitMinusCredit > 0) lines.add(new PlanLine(re, reName, netDebitMinusCredit, 0));       // loss
            else if (netDebitMinusCredit < 0) lines.add(new PlanLine(re, reName, 0, -netDebitMinusCredit)); // profit
            out.add(new Plan(scope.name(), -netDebitMinusCredit, List.copyOf(lines)));
        }
        return out;
    }

    @Transactional
    public Result close(String company, int fy, String user) {
        Company co = ledger.requireCompany(company);
        List<String> blockers = blockers(co, fy);
        if (!blockers.isEmpty()) throw new LedgerException(blockers);
        LocalDate from = FiscalCalendar.firstDay(fy, co.fyStartMonth());
        LocalDate to = FiscalCalendar.lastDay(fy, co.fyStartMonth());
        String label = FiscalCalendar.fyShort(fy, co.fyStartMonth());
        List<Plan> plans = plans(co, fy);

        List<String> numbers = new ArrayList<>();
        for (Plan p : plans) {
            List<Draft.DraftLine> lines = new ArrayList<>();
            for (PlanLine l : p.lines()) lines.add(new Draft.DraftLine(l.account(), l.debit() > 0 ? l.debit() : null, l.credit() > 0 ? l.credit() : null,
                    "Year-end close FY " + label));
            JournalEntry e = ledger.appendClosing(new Draft(company, to, EntryType.CLOSING, EntryScope.valueOf(p.scope()),
                    "Year-end close FY " + label + " (" + p.scope() + "): P&L to retained earnings", "YE-" + label, lines, null), user);
            numbers.add(e.number());
        }

        // Sanity: after closing, every P&L account nets to zero in the year, in both ledgers.
        Map<String, Account> accounts = new LinkedHashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        for (Ledger l : Ledger.values()) {
            for (var e : store.balances(company, l, from, to, LedgerStore.Basis.LOCAL, true).entrySet()) {
                Account a = accounts.get(e.getKey());
                if (a != null && (a.type() == AccountType.INCOME || a.type() == AccountType.EXPENSE) && e.getValue().debit() != e.getValue().credit()) {
                    throw new LedgerException("Year-end close failed: " + a.code() + " does not net to zero in " + l + ".");
                }
            }
        }

        for (FiscalPeriod p : store.periods(company)) {
            if (p.fy() == fy && p.status() == PeriodStatus.OPEN) store.updatePeriodStatus(company, p.id(), PeriodStatus.CLOSED);
        }

        List<LedgerStore.CarryRow> carry = new ArrayList<>();
        for (Ledger l : Ledger.values()) {
            for (var e : new TreeMap<>(store.balances(company, l, null, to, LedgerStore.Basis.LOCAL, true)).entrySet()) {
                Account a = accounts.get(e.getKey());
                if (a == null || a.type() == AccountType.INCOME || a.type() == AccountType.EXPENSE) continue;
                long net = e.getValue().debit() - e.getValue().credit();
                if (net == 0) continue;
                carry.add(new LedgerStore.CarryRow(l.name(), a.code(), Math.max(net, 0), Math.max(-net, 0)));
            }
        }
        store.insertFiscalYearClose(new FiscalYearClose(company, fy, Instant.now(clock).truncatedTo(ChronoUnit.MICROS), user,
                co.retainedEarningsAccount(), String.join(",", numbers)), carry);
        ledger.audit(user, "FISCAL_YEAR_CLOSED", company + " FY " + label + ": " + numbers.size() + " closing entr" + (numbers.size() == 1 ? "y" : "ies")
                + " " + numbers + ", " + carry.size() + " carry-forward rows");
        return new Result(company, fy, List.copyOf(numbers), plans, carry.size());
    }

    @Transactional(readOnly = true)
    public List<FiscalYearClose> closes(String company) {
        ledger.requireCompany(company);
        return store.closes(company);
    }

    @Transactional(readOnly = true)
    public List<LedgerStore.CarryRow> carryForward(String company, int fy, Ledger ledgerId) {
        ledger.requireCompany(company);
        return store.carryForward(company, fy, ledgerId);
    }
}
