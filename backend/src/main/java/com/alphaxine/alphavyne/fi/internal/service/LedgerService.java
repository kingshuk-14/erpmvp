package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.AuditRecord;
import com.alphaxine.alphavyne.fi.internal.domain.ChartOfAccounts;
import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.Frameworks;
import com.alphaxine.alphavyne.fi.internal.domain.Hashing;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.service.DraftValidator.Kind;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.SubledgerStore;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * All write-side accounting rules. Invariants (per company code):
 *  1. Every entry balances in the local AND the group currency (integer minor units).
 *  2. Posted entries are immutable; corrections are made only by reversal.
 *  3. Entries post only to existing OPEN periods and to active, postable accounts assigned to the company.
 *  4. Entry numbers are gapless per company/type/fiscal year and entries are SHA-256 hash-chained per company.
 *  5. Entry scope decides which ledger(s) receive the entry: ALL, IND_AS or US_GAAP.
 *  6. Reconciliation (AP/AR) accounts are posted only with a business partner, only by trusted callers, and create open items.
 * The database re-enforces 1-3 and 6 with triggers (see V1 and V2 migrations).
 *
 * Multi-currency: line amounts are given in the line's transaction currency; they are converted to the company's local
 * currency (the ledger) and to its group currency with {@link FxConverter}. Rounding: each line is converted and rounded
 * half-up on its own; if the converted debits and credits then differ by at most one minor unit per line (pure rounding),
 * the difference is absorbed by the largest line on the short side so the entry balances exactly; a larger difference is a
 * real imbalance (the caller must add an exchange-difference line) and is rejected.
 */
@Service
public class LedgerService {

    public static final String GENESIS = "GENESIS";

    private final LedgerStore store;
    private final SubledgerStore subledger;
    private final FxConverter fx;
    private final MasterDataDirectory masterData;
    private final Clock clock;
    private final GoLiveGate gate;
    private final LedgerDimensionPolicy dimensions;
    private final PostingControlPolicy controls;

    public LedgerService(LedgerStore store, SubledgerStore subledger, FxConverter fx, MasterDataDirectory masterData, Clock clock) {
        this(store, subledger, fx, masterData, clock, GoLiveGate.OPEN);
    }

    public LedgerService(LedgerStore store, SubledgerStore subledger, FxConverter fx, MasterDataDirectory masterData, Clock clock, GoLiveGate gate) {
        this(store, subledger, fx, masterData, clock, gate, LedgerDimensionPolicy.OFF);
    }

    public LedgerService(LedgerStore store, SubledgerStore subledger, FxConverter fx, MasterDataDirectory masterData, Clock clock, GoLiveGate gate, LedgerDimensionPolicy dimensions) {
        this(store, subledger, fx, masterData, clock, gate, dimensions, PostingControlPolicy.OFF);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public LedgerService(LedgerStore store, SubledgerStore subledger, FxConverter fx, MasterDataDirectory masterData, Clock clock, GoLiveGate gate, LedgerDimensionPolicy dimensions, PostingControlPolicy controls) {
        this.controls = controls;
        this.dimensions = dimensions;
        this.gate = gate;
        this.store = store;
        this.subledger = subledger;
        this.fx = fx;
        this.masterData = masterData;
        this.clock = clock;
    }

    // ---- posting -------------------------------------------------------------------------------------

    /** A person's manual journal: no reconciliation accounts. */
    @Transactional
    public JournalEntry post(Draft draft, String user) {
        return append(draft, user, Kind.MANUAL, null);
    }

    /** Trusted FI-internal callers (posting engine, demo loader). Never exposed by a controller. */
    @Transactional
    public JournalEntry postFromModule(Draft draft, String user) {
        return append(draft, user, Kind.SYSTEM, null);
    }

    /** Why an entry cannot be reversed now, or null when it can (read-only; the checks of {@link #reverse} in their order). {@code reasonMissing} adds the "reason is required" problem. */
    @Transactional(readOnly = true)
    public String reversalBlocker(String company, String number, boolean reasonMissing) {
        JournalEntry orig = store.findEntry(company, number).orElse(null);
        if (orig == null) return "Entry " + number + " not found in company code " + company + ".";
        if (orig.type() == EntryType.REVERSAL) return "A reversal entry cannot itself be reversed; post a new entry.";
        if (orig.type() == EntryType.CLOSING) return "A year-end closing entry cannot be reversed.";
        String already = store.reversals(company).get(number);
        if (already != null) return "Entry " + number + " was already reversed by " + already + ".";
        if (reasonMissing) return "A reason is required to reverse an entry.";
        for (OpenItem i : subledger.itemsOfEntry(company, number)) {
            if (!i.open() || i.residualTxn() != i.amountTxn()) {
                return "Entry " + number + " has open items that are already cleared (partly or fully); reverse the clearing first - not supported yet - or post a correcting document.";
            }
        }
        return null;
    }

    @Transactional
    public JournalEntry reverse(String company, String number, LocalDate date, String reason, String user) {
        String blocked = reversalBlocker(company, number, reason == null || reason.isBlank());
        if (blocked != null) throw new LedgerException(blocked);
        JournalEntry orig = store.findEntry(company, number).orElseThrow();
        List<OpenItem> origItems = subledger.itemsOfEntry(company, number);

        List<Draft.DraftLine> swapped = new ArrayList<>();
        List<JournalLine> exact = new ArrayList<>();
        for (JournalLine l : orig.lines()) {
            swapped.add(new Draft.DraftLine(l.account(), l.credit(), l.debit(), l.memo(), l.currency(), l.rate(), l.partner(), l.dims()));
            exact.add(new JournalLine(l.account(), l.credit(), l.debit(), l.memo(), l.currency(), l.txnCredit(), l.txnDebit(), l.rate(),
                    l.groupCredit(), l.groupDebit(), l.partner(), l.dims()));   // a reversal repeats the dimensions of the entry it reverses, whatever the switch says now
        }
        Draft draft = new Draft(company, date != null ? date : orig.date(), EntryType.REVERSAL, orig.scope(),
                "Reversal of " + orig.number() + ": " + reason.trim(), orig.number(), swapped, orig.number());
        JournalEntry rev = append(draft, user, Kind.REVERSAL, exact, orig.type() == EntryType.MIGRATION || orig.type() == EntryType.OPENING);

        // The original's open items and the reversal's offsetting items clear each other.
        if (!origItems.isEmpty()) {
            List<OpenItem> revItems = subledger.itemsOfEntry(company, rev.number());
            OpenItem first = origItems.get(0);
            long cid = subledger.insertClearing(new Clearing(0, company, first.subledger(), first.partnerId(), "REVERSAL",
                    "Reversal " + rev.number() + " of " + number, now(), user == null ? "system" : user));
            for (OpenItem i : origItems) subledger.updateItem(i.id(), 0, 0, "CLEARED", cid);
            for (OpenItem i : revItems) subledger.updateItem(i.id(), 0, 0, "CLEARED", cid);
        }
        return rev;
    }

    /** Runs every check of {@link #postFromModule} (company, periods, accounts, currencies, rates, balance) without writing anything. */
    @Transactional(readOnly = true)
    public List<String> dryRun(Draft draft) {
        Company company = draft.companyCode() == null ? null : store.company(draft.companyCode()).orElse(null);
        if (company == null) return List.of("Company code " + draft.companyCode() + " is not set up in Finance.");
        DraftValidator.Context cx = new DraftValidator.Context(company, accountMap(), store.assignedAccounts(company.code()),
                periodMap(company.code()), Kind.SYSTEM, fx::currencyExists, masterData::businessPartnerHasRole);
        List<String> errors = new ArrayList<>(DraftValidator.validate(draft, cx));
        if (errors.isEmpty()) {
            Draft prepared = dimensions.prepare(company, draft, accountMap(), errors);
            if (errors.isEmpty()) convert(prepared, company, errors);
        }
        return errors;
    }

    /** Package-private for the year-end routine. */
    JournalEntry appendClosing(Draft draft, String user) {
        return append(draft, user, Kind.CLOSING, null);
    }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }   // Postgres precision

    private JournalEntry append(Draft draft, String user, Kind kind, List<JournalLine> exactLines) {
        return append(draft, user, kind, exactLines, false);
    }

    /** {@code exemptReversal}: this is the reversal of an opening / migration document (a rolled-back import), which is part of loading the opening position. */
    private JournalEntry append(Draft draft, String user, Kind kind, List<JournalLine> exactLines, boolean exemptReversal) {
        Company company = draft.companyCode() == null ? null : store.company(draft.companyCode()).orElse(null);
        if (company == null) {
            throw new LedgerException("Company code " + draft.companyCode() + " is not set up in Finance.");
        }
        // Go-live gate (A-812): the single posting choke point. Opening / migration documents are how the opening position is loaded, so they are exempt.
        if (!exemptReversal && draft.type() != EntryType.MIGRATION && draft.type() != EntryType.OPENING) gate.require(company.code());
        Map<String, Account> accounts = accountMap();
        DraftValidator.Context cx = new DraftValidator.Context(company, accounts, store.assignedAccounts(company.code()),
                periodMap(company.code()), kind, fx::currencyExists, masterData::businessPartnerHasRole);
        List<String> errors = new ArrayList<>(DraftValidator.validate(draft, cx));
        // B1 posting controls (FI-005, FI-006, FI-014): company rules; the policy is OFF (reads nothing) until a control is switched on. Reversal of an opening / migration document is exempt.
        if (errors.isEmpty() && !exemptReversal) controls.checkDraft(company, draft, kind, accounts, user, errors);

        List<JournalLine> lines = exactLines;
        if (errors.isEmpty() && lines == null) {
            // A-1300: derive and check the ledger dimensions (switch on) or drop them (switch off, and always for the year-end closing entry).
            Draft prepared = kind == Kind.CLOSING ? LedgerDimensionPolicy.withoutDimensions(draft) : dimensions.prepare(company, draft, accounts, errors);
            if (errors.isEmpty()) lines = convert(prepared, company, errors);
            if (errors.isEmpty() && !exemptReversal) controls.checkLines(company, draft, kind, lines, accounts, user, errors);   // FI-145 limits, in local amounts
        }
        if (!errors.isEmpty()) throw new LedgerException(errors);

        // Only now take the company's chain lock: nothing above wrote anything, so a rejected draft leaves no trace.
        LedgerStore.Head head = store.lockHead(company.code());
        int fy = FiscalCalendar.fiscalYearOf(draft.date(), company.fyStartMonth());
        String key = draft.type().prefix() + "/" + FiscalCalendar.fyShort(fy, company.fyStartMonth());
        long n = store.nextCounter(company.code(), key);

        JournalEntry unsigned = new JournalEntry(
                company.code(),
                head.lastSeq() + 1,
                key + "/" + String.format("%06d", n),
                draft.date(),
                FiscalCalendar.periodIdOf(draft.date()),
                fy,
                draft.type(),
                draft.scope(),
                draft.narration().trim(),
                draft.reference() == null ? "" : draft.reference().trim(),
                company.localCurrency(),
                company.groupCurrency(),
                List.copyOf(lines),
                user,
                now(),
                draft.reversalOf(),
                head.lastHash(),
                null,
                Hashing.versionFor(lines));
        JournalEntry entry = withHash(unsigned);
        store.insertEntry(entry);
        store.updateHead(company.code(), entry.seq(), entry.hash());
        createOpenItems(entry, accounts);
        return entry;
    }

    private void createOpenItems(JournalEntry e, Map<String, Account> accounts) {
        int lineNo = 1;
        for (JournalLine l : e.lines()) {
            Account a = accounts.get(l.account());
            if (a != null && a.reconType() != null) {
                boolean ar = a.reconType().equals("AR");
                long txn = ar ? l.txnDebit() - l.txnCredit() : l.txnCredit() - l.txnDebit();
                long local = ar ? l.debit() - l.credit() : l.credit() - l.debit();
                subledger.insertOpenItem(new OpenItem(0, e.companyCode(), a.reconType(), l.partner(), e.number(), lineNo, a.code(),
                        e.date(), l.currency(), txn, local, txn, local, "OPEN", null));
            }
            lineNo++;
        }
    }

    /** Converts every line to local and group amounts; adds problems to {@code errors}. */
    private List<JournalLine> convert(Draft d, Company co, List<String> errors) {
        String local = co.localCurrency();
        String group = co.groupCurrency();
        List<Draft.DraftLine> in = d.lines();
        int size = in.size();
        String[] cur = new String[size];
        BigDecimal[] rate = new BigDecimal[size];
        long[] tdr = new long[size], tcr = new long[size], ldr = new long[size], lcr = new long[size];
        boolean anyForeign = false;
        java.util.Set<String> currencies = new java.util.LinkedHashSet<>();
        for (int i = 0; i < size; i++) {
            Draft.DraftLine l = in.get(i);
            cur[i] = l.currency() == null || l.currency().isBlank() ? local : l.currency();
            currencies.add(cur[i]);
            tdr[i] = l.debitOrZero();
            tcr[i] = l.creditOrZero();
            try {
                if (cur[i].equals(local)) {
                    rate[i] = BigDecimal.ONE;
                    ldr[i] = tdr[i];
                    lcr[i] = tcr[i];
                } else {
                    anyForeign = true;
                    rate[i] = l.rate() != null ? com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath.storedScale(l.rate())
                            : fx.rate(cur[i], local, d.date());
                    if (rate[i].signum() <= 0) throw new LedgerException("exchange rate is too small");
                    ldr[i] = tdr[i] == 0 ? 0 : fx.convert(tdr[i], cur[i], local, rate[i]);
                    lcr[i] = tcr[i] == 0 ? 0 : fx.convert(tcr[i], cur[i], local, rate[i]);
                    if (ldr[i] == 0 && lcr[i] == 0) {
                        errors.add("Line " + (i + 1) + ": amount is too small - it rounds to zero in " + local + ".");
                    }
                }
            } catch (LedgerException ex) {
                errors.add("Line " + (i + 1) + ": " + ex.getMessage());
            }
        }
        if (!errors.isEmpty()) return null;

        // Transaction-currency balance when the whole entry is in one currency.
        if (currencies.size() == 1) {
            long dr = sum(tdr), cr = sum(tcr);
            if (dr != cr) {
                String c = currencies.iterator().next();
                errors.add("Entry is out of balance: debits " + dr + " ≠ credits " + cr + " (minor units" + (c.equals(local) ? "" : ", " + c) + ").");
                return null;
            }
        }
        // Local balance: exact, or a pure rounding difference that is absorbed.
        long diff = sum(ldr) - sum(lcr);
        if (diff != 0) {
            if (!anyForeign || Math.abs(diff) > size) {
                errors.add("Entry is out of balance: debits " + sum(ldr) + " ≠ credits " + sum(lcr) + " in " + local
                        + " (minor units); add an exchange-difference line.");
                return null;
            }
            if (diff > 0) addToLargest(lcr, diff); else addToLargest(ldr, -diff);
        }
        for (int i = 0; i < size; i++) {
            if (ldr[i] > DraftValidator.MAX_AMOUNT || lcr[i] > DraftValidator.MAX_AMOUNT) {
                errors.add("Line " + (i + 1) + ": amount exceeds the maximum supported value.");
                return null;
            }
        }

        // Group currency from the (final) local amounts.
        long[] gdr = new long[size], gcr = new long[size];
        if (group.equals(local)) {
            System.arraycopy(ldr, 0, gdr, 0, size);
            System.arraycopy(lcr, 0, gcr, 0, size);
        } else {
            try {
                BigDecimal gr = fx.rate(local, group, d.date());
                for (int i = 0; i < size; i++) {
                    gdr[i] = ldr[i] == 0 ? 0 : fx.convert(ldr[i], local, group, gr);
                    gcr[i] = lcr[i] == 0 ? 0 : fx.convert(lcr[i], local, group, gr);
                }
            } catch (LedgerException ex) {
                errors.add(ex.getMessage());
                return null;
            }
            long gdiff = sum(gdr) - sum(gcr);
            if (gdiff != 0) {
                if (Math.abs(gdiff) > size) {
                    errors.add("Entry cannot be balanced in group currency " + group + ".");
                    return null;
                }
                if (gdiff > 0) addToLargest(gcr, gdiff); else addToLargest(gdr, -gdiff);
            }
        }

        List<JournalLine> out = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            Draft.DraftLine l = in.get(i);
            out.add(new JournalLine(l.account(), ldr[i], lcr[i], l.memo() == null ? "" : l.memo().trim(), cur[i], tdr[i], tcr[i],
                    rate[i], gdr[i], gcr[i], l.partner() == null || l.partner().isBlank() ? null : l.partner().trim(), l.dims()));
        }
        return out;
    }

    private static long sum(long[] a) { long s = 0; for (long v : a) s += v; return s; }

    /** Adds {@code amount} to the largest non-zero element. */
    private static void addToLargest(long[] a, long amount) {
        int best = -1;
        for (int i = 0; i < a.length; i++) if (a[i] > 0 && (best < 0 || a[i] > a[best])) best = i;
        if (best >= 0) a[best] += amount;
    }

    private static JournalEntry withHash(JournalEntry e) {
        String h = Hashing.hashOf(e);
        return new JournalEntry(e.companyCode(), e.seq(), e.number(), e.date(), e.periodId(), e.fy(), e.type(), e.scope(),
                e.narration(), e.reference(), e.localCurrency(), e.groupCurrency(), e.lines(), e.postedBy(), e.postedAt(),
                e.reversalOf(), e.prevHash(), h, e.hashVersion());
    }

    // ---- periods and master data -----------------------------------------------------------------------

    @Transactional
    public void setPeriodStatus(String company, String periodId, PeriodStatus status, String user) {
        requireCompany(company);
        FiscalPeriod p = periodMap(company).get(periodId);
        if (p == null) throw new LedgerException("Period " + periodId + " does not exist in company code " + company + ".");
        if (status == null) throw new LedgerException("Status must be OPEN or CLOSED.");
        if (status == PeriodStatus.OPEN && store.closes(company).stream().anyMatch(c -> c.fy() == p.fy())) {
            throw new LedgerException("Fiscal year " + p.fy() + " is closed for good; its periods cannot be reopened.");
        }
        store.updatePeriodStatus(company, periodId, status);
        audit(user, "PERIOD_STATUS", company + " " + periodId + " → " + status);
    }

    @Transactional
    public void addFiscalYear(String company, int startYear, String user) {
        Company co = requireCompany(company);
        if (startYear < 1990 || startYear > 2200) throw new LedgerException("Invalid fiscal year.");
        boolean exists = store.periods(company).stream().anyMatch(p -> p.fy() == startYear);
        if (exists) {
            throw new LedgerException("Fiscal year " + FiscalCalendar.fyShort(startYear, co.fyStartMonth()) + " already exists in company code " + company + ".");
        }
        store.insertPeriods(company, FiscalCalendar.periodsOf(startYear, co.fyStartMonth()));
        audit(user, "FISCAL_YEAR_ADDED", company + " FY starting " + startYear);
    }

    /** Every check of {@link #addAccount} without writing (the data-migration dry run uses it). */
    public List<String> checkNewAccount(NewAccount req, String companyCode) {
        List<String> errors = new ArrayList<>();
        String code = req.code() == null ? "" : req.code().trim();
        Map<String, Account> accounts = accountMap();
        if (!code.matches("^[1-5]\\d{5}$")) errors.add("Account code must be 6 digits starting with 1–5.");
        else if (accounts.containsKey(code)) errors.add("Account " + code + " already exists.");
        if (req.name() == null || req.name().isBlank()) errors.add("Account name is required.");
        if (companyCode != null && !companyCode.isBlank() && store.company(companyCode).isEmpty()) {
            errors.add("Company code " + companyCode + " is not set up in Finance.");
        }

        AccountType type = null;
        if (errors.isEmpty()) {
            type = AccountType.ofCode(code);
            String parent = ChartOfAccounts.groupCodeOf(code);
            Account g = accounts.get(parent);
            if (g == null || !g.group()) errors.add("No group account " + parent + " exists for this code range.");
        }
        String recon = req.reconType() == null || req.reconType().isBlank() ? null : req.reconType();
        if (errors.isEmpty() && recon != null) {
            if (!recon.equals("AR") && !recon.equals("AP")) errors.add("Reconciliation type must be AR or AP.");
            else if (recon.equals("AR") && type != AccountType.ASSET) errors.add("An AR reconciliation account must be an asset account (code 1xxxxx).");
            else if (recon.equals("AP") && type != AccountType.LIABILITY) errors.add("An AP reconciliation account must be a liability account (code 2xxxxx).");
        }
        if (errors.isEmpty()) {
            checkMapping(errors, Ledger.IND_AS, req.indAsLine(), type);
            checkMapping(errors, Ledger.US_GAAP, req.gaapLine(), type);
        }
        return errors;
    }

    /** Adds an account to the shared master; when {@code companyCode} is given it is assigned to that company as well. */
    @Transactional
    public Account addAccount(NewAccount req, String companyCode, String user) {
        List<String> errors = checkNewAccount(req, companyCode);
        if (!errors.isEmpty()) throw new LedgerException(errors);
        String code = req.code().trim();
        AccountType type = AccountType.ofCode(code);
        String parent = ChartOfAccounts.groupCodeOf(code);
        String recon = req.reconType() == null || req.reconType().isBlank() ? null : req.reconType();
        Account acc = new Account(code, req.name().trim(), type, false, parent, true, req.indAsLine(), req.gaapLine(), recon);
        store.insertAccount(acc);
        if (companyCode != null && !companyCode.isBlank()) store.assignAccount(companyCode, code);
        audit(user, "ACCOUNT_ADDED", code + " " + acc.name() + (companyCode == null || companyCode.isBlank() ? "" : " (assigned to " + companyCode + ")"));
        return acc;
    }

    public record AccountChange(String name, String indAsLine, String gaapLine, Boolean active, Boolean deletionFlag) {}

    /**
     * FI-012: changes an account after creation: its name, its reporting lines, blocking and unblocking for posting, and the deletion flag. The code, the type and the reconciliation type never change, no account is physically
     * deleted, and nothing is posted. The deletion flag needs a blocked account whose balance is nil in every company; unblocking clears the flag. A reconciliation account cannot be blocked (the sub-ledger needs it).
     */
    @Transactional
    public Account updateAccount(String code, AccountChange ch, String user) {
        Account a = accountMap().get(code);
        if (a == null) throw new LedgerException("Account " + code + " does not exist.");
        List<String> errors = new ArrayList<>();
        String name = ch.name() == null ? a.name() : ch.name().trim();
        if (name.isBlank()) errors.add("Account name is required.");
        boolean active = ch.active() == null ? a.active() : ch.active();
        boolean flag = ch.deletionFlag() == null ? store.deletionFlagged().contains(code) : ch.deletionFlag();
        if (a.group() && (ch.indAsLine() != null || ch.gaapLine() != null || ch.active() != null || ch.deletionFlag() != null)) errors.add("A group account can only be renamed.");
        if (!a.group()) {
            if (ch.indAsLine() != null) checkMapping(errors, Ledger.IND_AS, ch.indAsLine(), a.type());
            if (ch.gaapLine() != null) checkMapping(errors, Ledger.US_GAAP, ch.gaapLine(), a.type());
            if (!active && a.reconType() != null) errors.add("Account " + code + " is a reconciliation account of the " + a.reconType() + " sub-ledger and cannot be blocked.");
            if (active && ch.active() != null && !a.active()) flag = false;   // unblocking clears the deletion flag
            if (flag && active) errors.add("Only a blocked account can be flagged for deletion: block it first.");
            if (flag && !active) for (Company c : store.companies()) {
                LedgerStore.Balance b = store.balances(c.code(), Ledger.IND_AS, null, null, LedgerStore.Basis.LOCAL, true).get(code);
                if (b != null && b.debit() - b.credit() != 0) errors.add("Account " + code + " still has a balance in company " + c.code() + "; clear it before flagging the account for deletion.");
            }
        }
        if (!errors.isEmpty()) throw new LedgerException(errors);
        boolean wasFlag = store.deletionFlagged().contains(code);
        store.updateAccount(code, name, a.group() ? null : ch.indAsLine(), a.group() ? null : ch.gaapLine(), active, flag);
        audit(user, "ACCOUNT_CHANGED", code + ": name '" + a.name() + "' -> '" + name + "'; active " + a.active() + " -> " + active + "; deletion flag " + wasFlag + " -> " + flag
                + (ch.indAsLine() != null || ch.gaapLine() != null ? "; reporting lines " + a.indAsLine() + "/" + a.gaapLine() + " -> " + (ch.indAsLine() == null ? a.indAsLine() : ch.indAsLine()) + "/" + (ch.gaapLine() == null ? a.gaapLine() : ch.gaapLine()) : ""));
        return accountMap().get(code);
    }

    /** Makes existing accounts postable in a company code (its chart of accounts). */
    @Transactional
    public int assignAccounts(String company, List<String> codes, String user) {
        requireCompany(company);
        Map<String, Account> accounts = accountMap();
        List<String> errors = new ArrayList<>();
        if (codes == null || codes.isEmpty()) errors.add("Select at least one account.");
        else for (String c : codes) if (!accounts.containsKey(c)) errors.add("Account " + c + " does not exist.");
        if (!errors.isEmpty()) throw new LedgerException(errors);
        Set<String> had = store.assignedAccounts(company);
        int added = 0;
        for (String c : codes) if (!had.contains(c)) { store.assignAccount(company, c); added++; }
        audit(user, "ACCOUNTS_ASSIGNED", company + ": " + added + " account(s) added");
        return added;
    }

    private static void checkMapping(List<String> errors, Ledger ledger, String key, AccountType type) {
        String name = Frameworks.of(ledger).name();
        if (key == null || key.isBlank()) errors.add("Select a " + name + " reporting line.");
        else if (!Frameworks.keyMatchesType(ledger, key, type)) {
            errors.add(name + " line " + key + " does not fit a " + type.name().toLowerCase() + " account.");
        }
    }

    /** First start-up: load the default chart of accounts into the shared account master. */
    @Transactional
    public boolean bootstrapIfEmpty() {
        if (!store.accounts().isEmpty()) return false;
        ChartOfAccounts.defaults().forEach(store::insertAccount);
        audit("system", "BOOTSTRAP", "Default chart of accounts loaded");
        return true;
    }

    // ---- integrity ---------------------------------------------------------------------------------------

    /** Re-computes every hash, link, sequence number and balance of one company's chain. O(n): audits and periodic jobs. */
    @Transactional(readOnly = true)
    public IntegrityResult verifyChain(String company) {
        String prev = GENESIS;
        int checked = 0;
        for (JournalEntry e : store.entries(company)) {
            if (e.totalDebit() != e.totalCredit()) {
                return new IntegrityResult(false, checked, e.number(), "Entry is out of balance");
            }
            if (e.hashVersion() >= 2 && e.totalGroupDebit() != e.totalGroupCredit()) {
                return new IntegrityResult(false, checked, e.number(), "Entry is out of balance in group currency");
            }
            if (e.seq() != checked + 1L) {
                return new IntegrityResult(false, checked, e.number(), "Sequence gap or duplicate (expected " + (checked + 1) + ", found " + e.seq() + ")");
            }
            if (!e.prevHash().equals(prev)) {
                return new IntegrityResult(false, checked, e.number(), "Chain link broken");
            }
            if (!Hashing.hashOf(e).equals(e.hash())) {
                return new IntegrityResult(false, checked, e.number(), "Content does not match its hash");
            }
            prev = e.hash();
            checked++;
        }
        return new IntegrityResult(true, checked, null, null);
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    Company requireCompany(String company) {
        return store.company(company).orElseThrow(() -> new LedgerException("Company code " + company + " is not set up in Finance."));
    }

    void audit(String user, String action, String detail) {
        store.addAudit(new AuditRecord(now(), user == null ? "system" : user, action, detail));
    }

    private Map<String, Account> accountMap() {
        Map<String, Account> m = new LinkedHashMap<>();
        store.accounts().forEach(a -> m.put(a.code(), a));
        return m;
    }

    private Map<String, FiscalPeriod> periodMap(String company) {
        Map<String, FiscalPeriod> m = new LinkedHashMap<>();
        store.periods(company).forEach(p -> m.put(p.id(), p));
        return m;
    }
}
