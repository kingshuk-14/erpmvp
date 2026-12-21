package com.alphaxine.alphavyne.fi;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AuditRecord;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalYearClose;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Test double for the persistence port: lets the accounting rules be tested without a database. Per company code, like the real one. */
public class InMemoryLedgerStore implements LedgerStore {
    private final Map<String, Company> companies = new LinkedHashMap<>();
    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final Map<String, Set<String>> assigned = new LinkedHashMap<>();
    private final Map<String, Map<String, FiscalPeriod>> periods = new LinkedHashMap<>();
    private final Map<String, List<JournalEntry>> entries = new LinkedHashMap<>();
    private final Map<String, Map<String, Long>> counters = new LinkedHashMap<>();
    private final Map<String, Head> heads = new LinkedHashMap<>();
    private final Map<String, List<FiscalYearClose>> closes = new LinkedHashMap<>();
    private final Map<String, List<CarryRow>> carry = new LinkedHashMap<>();
    private final List<AuditRecord> audit = new ArrayList<>();

    @Override public List<Company> companies() { return new ArrayList<>(companies.values()); }
    @Override public Optional<Company> company(String c) { return Optional.ofNullable(companies.get(c)); }
    @Override public void insertCompany(Company c) {
        if (companies.putIfAbsent(c.code(), c) != null) throw new IllegalStateException("duplicate company");
        heads.put(c.code(), new Head(0, "GENESIS"));
    }
    @Override public void updateRetainedEarnings(String company, String account) {
        Company c = companies.get(company);
        companies.put(company, new Company(c.code(), c.localCurrency(), c.groupCurrency(), c.fyStartMonth(), account));
    }

    @Override public List<Account> accounts() { return new ArrayList<>(accounts.values()); }
    @Override public void insertAccount(Account a) { accounts.put(a.code(), a); }
    private final Set<String> flagged = new LinkedHashSet<>();
    @Override public void updateAccount(String code, String name, String indAsLine, String gaapLine, boolean active, boolean deletionFlag) {
        Account a = accounts.get(code);
        accounts.put(code, new Account(code, name, a.type(), a.group(), a.parent(), active, indAsLine == null ? a.indAsLine() : indAsLine, gaapLine == null ? a.gaapLine() : gaapLine, a.reconType()));
        if (deletionFlag) flagged.add(code); else flagged.remove(code);
    }
    @Override public Set<String> deletionFlagged() { return new LinkedHashSet<>(flagged); }
    @Override public Set<String> assignedAccounts(String company) { return new LinkedHashSet<>(assigned.getOrDefault(company, Set.of())); }
    @Override public void assignAccount(String company, String account) { assigned.computeIfAbsent(company, k -> new LinkedHashSet<>()).add(account); }

    @Override public List<FiscalPeriod> periods(String company) { return new ArrayList<>(periods.getOrDefault(company, Map.of()).values()); }
    @Override public void insertPeriods(String company, List<FiscalPeriod> p) { p.forEach(x -> periods.computeIfAbsent(company, k -> new LinkedHashMap<>()).put(x.id(), x)); }
    @Override public void updatePeriodStatus(String company, String id, PeriodStatus s) {
        FiscalPeriod p = periods.get(company).get(id);
        periods.get(company).put(id, new FiscalPeriod(p.id(), p.fy(), s));
    }

    @Override public Head lockHead(String company) { return heads.get(company); }
    @Override public void updateHead(String company, long seq, String hash) { heads.put(company, new Head(seq, hash)); }
    @Override public long nextCounter(String company, String key) { return counters.computeIfAbsent(company, k -> new LinkedHashMap<>()).merge(key, 1L, Long::sum); }
    @Override public void insertEntry(JournalEntry e) { entries.computeIfAbsent(e.companyCode(), k -> new ArrayList<>()).add(e); }

    @Override public Optional<JournalEntry> findEntry(String company, String number) {
        return entries.getOrDefault(company, List.of()).stream().filter(e -> e.number().equals(number)).findFirst();
    }
    @Override public List<JournalEntry> entries(String company) { return new ArrayList<>(entries.getOrDefault(company, List.of())); }
    @Override public Map<String, String> reversals(String company) {
        Map<String, String> m = new LinkedHashMap<>();
        entries.getOrDefault(company, List.of()).stream().filter(e -> e.reversalOf() != null).forEach(e -> m.put(e.reversalOf(), e.number()));
        return m;
    }

    private static boolean inRange(LocalDate d, LocalDate from, LocalDate to) {
        return (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to));
    }

    @Override public Map<String, Balance> balances(String company, Ledger ledger, LocalDate from, LocalDate to, Basis basis, boolean includeClosing) {
        Map<String, long[]> acc = new LinkedHashMap<>();
        for (JournalEntry e : entries.getOrDefault(company, List.of())) {
            if (!e.scope().includes(ledger) || !inRange(e.date(), from, to) || (!includeClosing && e.type() == EntryType.CLOSING)) continue;
            for (JournalLine l : e.lines()) {
                long[] b = acc.computeIfAbsent(l.account(), k -> new long[2]);
                b[0] += basis == Basis.GROUP ? l.groupDebit() : l.debit();
                b[1] += basis == Basis.GROUP ? l.groupCredit() : l.credit();
            }
        }
        Map<String, Balance> out = new LinkedHashMap<>();
        acc.forEach((k, v) -> out.put(k, new Balance(v[0], v[1])));
        return out;
    }

    @Override public Map<String, Balance> txnBalances(String company, Ledger ledger, String currency, LocalDate to) {
        Map<String, long[]> acc = new LinkedHashMap<>();
        for (JournalEntry e : entries.getOrDefault(company, List.of())) {
            if (!e.scope().includes(ledger) || !inRange(e.date(), null, to)) continue;
            for (JournalLine l : e.lines()) {
                if (!currency.equals(l.currency())) continue;
                long[] b = acc.computeIfAbsent(l.account(), k -> new long[2]);
                b[0] += l.txnDebit(); b[1] += l.txnCredit();
            }
        }
        Map<String, Balance> out = new LinkedHashMap<>();
        acc.forEach((k, v) -> out.put(k, new Balance(v[0], v[1])));
        return out;
    }

    @Override public Map<String, Balance> scopeBalances(String company, EntryScope scope, LocalDate from, LocalDate to) {
        Map<String, long[]> acc = new LinkedHashMap<>();
        for (JournalEntry e : entries.getOrDefault(company, List.of())) {
            if (e.scope() != scope || e.type() == EntryType.CLOSING || !inRange(e.date(), from, to)) continue;
            for (JournalLine l : e.lines()) {
                long[] b = acc.computeIfAbsent(l.account(), k -> new long[2]);
                b[0] += l.debit();
                b[1] += l.credit();
            }
        }
        Map<String, Balance> out = new LinkedHashMap<>();
        acc.forEach((k, v) -> out.put(k, new Balance(v[0], v[1])));
        return out;
    }

    @Override public long openingNet(String company, Ledger ledger, String account, LocalDate before) {
        long net = 0;
        for (JournalEntry e : entries.getOrDefault(company, List.of())) {
            if (!e.scope().includes(ledger) || !e.date().isBefore(before)) continue;
            for (JournalLine l : e.lines()) if (l.account().equals(account)) net += l.debit() - l.credit();
        }
        return net;
    }

    @Override public List<LedgerLine> ledgerLines(String company, Ledger ledger, String account, LocalDate from, LocalDate to) {
        List<LedgerLine> out = new ArrayList<>();
        for (JournalEntry e : entries.getOrDefault(company, List.of())) {
            if (!e.scope().includes(ledger) || !inRange(e.date(), from, to)) continue;
            for (JournalLine l : e.lines()) {
                if (l.account().equals(account)) {
                    out.add(new LedgerLine(e.date(), e.seq(), e.number(), e.narration(), l.memo(), l.debit(), l.credit()));
                }
            }
        }
        out.sort(Comparator.comparing(LedgerLine::date).thenComparingLong(LedgerLine::seq));
        return out;
    }

    @Override public List<FiscalYearClose> closes(String company) { return new ArrayList<>(closes.getOrDefault(company, List.of())); }
    @Override public void insertFiscalYearClose(FiscalYearClose c, List<CarryRow> rows) {
        closes.computeIfAbsent(c.companyCode(), k -> new ArrayList<>()).add(c);
        carry.put(c.companyCode() + "|" + c.fy(), new ArrayList<>(rows));
    }
    @Override public List<CarryRow> carryForward(String company, int fy, Ledger ledger) {
        return carry.getOrDefault(company + "|" + fy, List.of()).stream().filter(r -> r.ledger().equals(ledger.name())).toList();
    }

    @Override public void addAudit(AuditRecord r) { audit.add(r); }
    @Override public List<AuditRecord> audit() { return new ArrayList<>(audit); }

    /** Test-only: simulate someone editing the database behind the application's back. */
    public void tamper(String company, int index, JournalEntry replacement) { entries.get(company).set(index, replacement); }
}
