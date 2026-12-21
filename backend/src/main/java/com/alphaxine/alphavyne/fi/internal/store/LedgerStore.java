package com.alphaxine.alphavyne.fi.internal.store;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AuditRecord;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalYearClose;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Persistence port. The service layer holds all accounting rules; implementations only store and
 * aggregate. Everything is scoped by company code. Date arguments that are null mean "unbounded".
 */
public interface LedgerStore {

    record Head(long lastSeq, String lastHash) {}

    record Balance(long debit, long credit) {}

    record LedgerLine(LocalDate date, long seq, String number, String narration, String memo,
                      long debit, long credit) {}

    /** Amounts in the company's local currency or in the group currency. */
    enum Basis { LOCAL, GROUP }

    record CarryRow(String ledger, String account, long debit, long credit) {}

    // ---- companies ---------------------------------------------------------------------------

    List<Company> companies();

    Optional<Company> company(String code);

    /** Creates the company and its (empty) hash-chain head. */
    void insertCompany(Company c);

    void updateRetainedEarnings(String company, String account);

    // ---- chart of accounts -----------------------------------------------------------------------

    /** The shared account master (all companies). */
    List<Account> accounts();

    void insertAccount(Account account);

    /** Changes the name, the reporting lines (null = unchanged), the active flag (false = blocked for posting) and the deletion flag of an account. Nothing else of an account ever changes. */
    void updateAccount(String code, String name, String indAsLine, String gaapLine, boolean active, boolean deletionFlag);

    /** Codes of the accounts flagged for deletion (an account is never physically deleted: it stays in the books). */
    Set<String> deletionFlagged();

    /** Codes of the accounts assigned to (postable in) the company code. */
    Set<String> assignedAccounts(String company);

    /** Idempotent. */
    void assignAccount(String company, String account);

    // ---- periods -------------------------------------------------------------------------------

    List<FiscalPeriod> periods(String company);

    void insertPeriods(String company, List<FiscalPeriod> periods);

    void updatePeriodStatus(String company, String periodId, PeriodStatus status);

    // ---- chain head and numbering ---------------------------------------------------------------------

    /** Locks the company's chain head for the rest of the transaction (serialises postings in that company). */
    Head lockHead(String company);

    void updateHead(String company, long seq, String hash);

    /** Atomically increments and returns the company's counter for a key such as "JV/26-27". */
    long nextCounter(String company, String key);

    // ---- entries ------------------------------------------------------------------------------------------

    void insertEntry(JournalEntry entry);

    Optional<JournalEntry> findEntry(String company, String number);

    /** All entries of the company in posting order. */
    List<JournalEntry> entries(String company);

    /** original entry number -> number of the entry that reversed it. */
    Map<String, String> reversals(String company);

    // ---- aggregates ------------------------------------------------------------------------------------------

    /**
     * Debit/credit totals per account for entries visible in the ledger, within the date range.
     * {@code includeClosing=false} leaves out year-end closing entries (used for income statements).
     */
    Map<String, Balance> balances(String company, Ledger ledger, LocalDate from, LocalDate to, Basis basis, boolean includeClosing);

    /**
     * Debit and credit totals in the TRANSACTION currency {@code currency} per account, for the lines posted in that currency (WP-06, approval A-408: the balance of a
     * foreign-currency bank account next to its company-currency balance). Empty by default for stores that do not keep transaction amounts.
     */
    default Map<String, Balance> txnBalances(String company, Ledger ledger, String currency, LocalDate to) { return Map.of(); }

    default Map<String, Balance> balances(String company, Ledger ledger, LocalDate from, LocalDate to) {
        return balances(company, ledger, from, to, Basis.LOCAL, true);
    }

    /** Debit and credit totals (local currency) of one account for one combination of ledger dimensions; {@code dims} null = lines without any dimension. */
    record DimBalance(String account, com.alphaxine.alphavyne.fi.api.LineDimensions dims, long debit, long credit) {}

    /**
     * Totals per account AND per combination of ledger dimensions (A-1300), for the entries visible in the ledger within the range. The default reads the entries; the JDBC store aggregates in SQL.
     * Lines posted without dimensions are returned with {@code dims == null}, so the sum over all rows equals {@link #balances}.
     */
    default List<DimBalance> dimensionBalances(String company, Ledger ledger, LocalDate from, LocalDate to, boolean includeClosing) {
        Map<String, long[]> sums = new java.util.LinkedHashMap<>();
        Map<String, DimBalance> keys = new java.util.LinkedHashMap<>();
        for (JournalEntry e : entries(company)) {
            if (e.scope() != EntryScope.ALL && !e.scope().name().equals(ledger.name())) continue;
            if (!includeClosing && e.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.CLOSING) continue;
            if (from != null && e.date().isBefore(from)) continue;
            if (to != null && e.date().isAfter(to)) continue;
            for (var l : e.lines()) {
                String k = l.account() + "|" + l.dims();
                keys.putIfAbsent(k, new DimBalance(l.account(), l.dims(), 0, 0));
                long[] v = sums.computeIfAbsent(k, x -> new long[2]);
                v[0] += l.debit(); v[1] += l.credit();
            }
        }
        List<DimBalance> out = new java.util.ArrayList<>();
        sums.forEach((k, v) -> out.add(new DimBalance(keys.get(k).account(), keys.get(k).dims(), v[0], v[1])));
        return out;
    }

    /** Totals of entries whose scope is EXACTLY {@code scope} (not ALL when scope is IND_AS), closing entries excluded. Local currency. */
    Map<String, Balance> scopeBalances(String company, EntryScope scope, LocalDate from, LocalDate to);

    /** Net debit minus credit on an account for entries dated strictly before {@code before}. */
    long openingNet(String company, Ledger ledger, String account, LocalDate before);

    /** Postings on one account, ordered by date then sequence. */
    List<LedgerLine> ledgerLines(String company, Ledger ledger, String account, LocalDate from, LocalDate to);

    // ---- year-end -----------------------------------------------------------------------------------------------

    List<FiscalYearClose> closes(String company);

    void insertFiscalYearClose(FiscalYearClose close, List<CarryRow> carryForward);

    List<CarryRow> carryForward(String company, int fy, Ledger ledger);

    // ---- audit --------------------------------------------------------------------------------------------------

    void addAudit(AuditRecord record);

    List<AuditRecord> audit();
}
