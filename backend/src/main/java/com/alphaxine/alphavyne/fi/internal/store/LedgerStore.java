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

    default Map<String, Balance> balances(String company, Ledger ledger, LocalDate from, LocalDate to) {
        return balances(company, ledger, from, to, Basis.LOCAL, true);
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
