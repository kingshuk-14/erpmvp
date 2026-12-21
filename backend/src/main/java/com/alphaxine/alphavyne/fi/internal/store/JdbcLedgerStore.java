package com.alphaxine.alphavyne.fi.internal.store;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL implementation of the persistence port. Transactions are managed by the service layer;
 * every method here joins the caller's transaction.
 */
@Repository
public class JdbcLedgerStore implements LedgerStore {

    private final JdbcTemplate jdbc;

    public JdbcLedgerStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- companies --------------------------------------------------------------------------

    private static Company company(ResultSet rs, int n) throws SQLException {
        return new Company(rs.getString("company_code"), rs.getString("local_currency").trim(), rs.getString("group_currency").trim(),
                rs.getInt("fy_start_month"), rs.getString("retained_earnings_account").trim());
    }

    private static final String COMPANY_COLUMNS =
            "SELECT company_code, local_currency, group_currency, fy_start_month, retained_earnings_account FROM fi.company";

    @Override
    public List<Company> companies() { return jdbc.query(COMPANY_COLUMNS + " ORDER BY company_code", JdbcLedgerStore::company); }

    @Override
    public Optional<Company> company(String code) {
        return jdbc.query(COMPANY_COLUMNS + " WHERE company_code = ?", JdbcLedgerStore::company, code).stream().findFirst();
    }

    @Override
    public void insertCompany(Company c) {
        jdbc.update("INSERT INTO fi.company (company_code, local_currency, group_currency, fy_start_month, retained_earnings_account, "
                + "created_at, created_by) VALUES (?, ?, ?, ?, ?, now(), 'fi')",
                c.code(), c.localCurrency(), c.groupCurrency(), c.fyStartMonth(), c.retainedEarningsAccount());
        jdbc.update("INSERT INTO fi.ledger_head (company_code, last_seq, last_hash) VALUES (?, 0, 'GENESIS')", c.code());
    }

    @Override
    public void updateRetainedEarnings(String company, String account) {
        jdbc.update("UPDATE fi.company SET retained_earnings_account = ? WHERE company_code = ?", account, company);
    }

    // ---- accounts --------------------------------------------------------------------------

    @Override
    public List<Account> accounts() {
        return jdbc.query(
                "SELECT code, name, type, is_group, parent_code, active, ind_as_line, gaap_line, recon_type "
                        + "FROM fi.account ORDER BY code",
                (rs, n) -> new Account(
                        rs.getString("code").trim(),
                        rs.getString("name"),
                        AccountType.valueOf(rs.getString("type")),
                        rs.getBoolean("is_group"),
                        trimOrNull(rs.getString("parent_code")),
                        rs.getBoolean("active"),
                        rs.getString("ind_as_line"),
                        rs.getString("gaap_line"),
                        rs.getString("recon_type")));
    }

    @Override
    public void insertAccount(Account a) {
        jdbc.update(
                "INSERT INTO fi.account (code, name, type, is_group, parent_code, active, ind_as_line, gaap_line, recon_type) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                a.code(), a.name(), a.type().name(), a.group(), a.parent(), a.active(), a.indAsLine(), a.gaapLine(), a.reconType());
    }

    @Override
    public void updateAccount(String code, String name, String indAsLine, String gaapLine, boolean active, boolean deletionFlag) {
        jdbc.update("UPDATE fi.account SET name = ?, ind_as_line = COALESCE(?, ind_as_line), gaap_line = COALESCE(?, gaap_line), active = ?, deletion_flag = ? WHERE code = ?", name, indAsLine, gaapLine, active, deletionFlag, code);
    }

    @Override
    public Set<String> deletionFlagged() {
        return new java.util.LinkedHashSet<>(jdbc.query("SELECT code FROM fi.account WHERE deletion_flag ORDER BY code", (rs, n) -> rs.getString("code").trim()));
    }

    @Override
    public Set<String> assignedAccounts(String company) {
        return new LinkedHashSet<>(jdbc.query("SELECT account_code FROM fi.company_account WHERE company_code = ? ORDER BY account_code",
                (rs, n) -> rs.getString(1).trim(), company));
    }

    @Override
    public void assignAccount(String company, String account) {
        jdbc.update("INSERT INTO fi.company_account (company_code, account_code) VALUES (?, ?) ON CONFLICT DO NOTHING", company, account);
    }

    // ---- periods ---------------------------------------------------------------------------

    @Override
    public List<FiscalPeriod> periods(String company) {
        return jdbc.query("SELECT id, fy, status FROM fi.fiscal_period WHERE company_code = ? ORDER BY id",
                (rs, n) -> new FiscalPeriod(rs.getString("id").trim(), rs.getInt("fy"),
                        PeriodStatus.valueOf(rs.getString("status"))), company);
    }

    @Override
    public void insertPeriods(String company, List<FiscalPeriod> periods) {
        List<Object[]> batch = new ArrayList<>();
        for (FiscalPeriod p : periods) batch.add(new Object[] {company, p.id(), p.fy(), p.status().name()});
        jdbc.batchUpdate("INSERT INTO fi.fiscal_period (company_code, id, fy, status) VALUES (?, ?, ?, ?)", batch);
    }

    @Override
    public void updatePeriodStatus(String company, String periodId, PeriodStatus status) {
        jdbc.update("UPDATE fi.fiscal_period SET status = ? WHERE company_code = ? AND id = ?", status.name(), company, periodId);
    }

    // ---- chain head and numbering ---------------------------------------------------------------

    @Override
    public Head lockHead(String company) {
        return jdbc.queryForObject("SELECT last_seq, last_hash FROM fi.ledger_head WHERE company_code = ? FOR UPDATE",
                (rs, n) -> new Head(rs.getLong("last_seq"), rs.getString("last_hash")), company);
    }

    @Override
    public void updateHead(String company, long seq, String hash) {
        jdbc.update("UPDATE fi.ledger_head SET last_seq = ?, last_hash = ? WHERE company_code = ?", seq, hash, company);
    }

    @Override
    public long nextCounter(String company, String key) {
        Long v = jdbc.queryForObject(
                "INSERT INTO fi.number_counter (company_code, key, last_value) VALUES (?, ?, 1) "
                        + "ON CONFLICT (company_code, key) DO UPDATE SET last_value = number_counter.last_value + 1 "
                        + "RETURNING last_value",
                Long.class, company, key);
        return v == null ? 1L : v;
    }

    // ---- entries -----------------------------------------------------------------------------

    private static final String ENTRY_COLUMNS =
            "SELECT company_code, seq, number, entry_date, period_id, fy, type, scope, narration, reference, reversal_of, "
                    + "local_currency, group_currency, posted_by, posted_at, prev_hash, hash, hash_version FROM fi.journal_entry";

    @Override
    public void insertEntry(JournalEntry e) {
        jdbc.update(
                "INSERT INTO fi.journal_entry (company_code, seq, number, entry_date, period_id, fy, type, scope, narration, "
                        + "reference, reversal_of, local_currency, group_currency, posted_by, posted_at, prev_hash, hash, hash_version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                e.companyCode(), e.seq(), e.number(), e.date(), e.periodId(), e.fy(), e.type().name(), e.scope().name(),
                e.narration(), e.reference(), e.reversalOf(), e.localCurrency(), e.groupCurrency(), e.postedBy(),
                OffsetDateTime.ofInstant(e.postedAt(), ZoneOffset.UTC), e.prevHash(), e.hash(), e.hashVersion());

        List<Object[]> batch = new ArrayList<>();
        int lineNo = 1;
        for (JournalLine l : e.lines()) {
            batch.add(new Object[] {e.companyCode(), e.number(), lineNo++, l.account(), l.debit(), l.credit(), l.memo(),
                    l.currency(), l.txnDebit(), l.txnCredit(), l.rate(), l.groupDebit(), l.groupCredit(), l.partner(),
                    l.dims() == null ? null : l.dims().costCentre(), l.dims() == null ? null : l.dims().profitCentre(), l.dims() == null ? null : l.dims().segment(),
                    l.dims() == null ? null : l.dims().project(), l.dims() == null ? null : l.dims().wbs()});
        }
        jdbc.batchUpdate("INSERT INTO fi.journal_line (company_code, entry_number, line_no, account_code, debit, credit, memo, "
                + "txn_currency, txn_debit, txn_credit, rate, group_debit, group_credit, partner_id, cost_centre, profit_centre, segment, project_code, wbs_code) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", batch);
    }

    @Override
    public Optional<JournalEntry> findEntry(String company, String number) {
        Map<String, List<JournalLine>> lines = loadLines(company, number);
        List<JournalEntry> found = jdbc.query(ENTRY_COLUMNS + " WHERE company_code = ? AND number = ?",
                (rs, n) -> entryFrom(rs, lines), company, number);
        return found.stream().findFirst();
    }

    @Override
    public List<JournalEntry> entries(String company) {
        Map<String, List<JournalLine>> lines = loadLines(company, null);
        return jdbc.query(ENTRY_COLUMNS + " WHERE company_code = ? ORDER BY seq", (rs, n) -> entryFrom(rs, lines), company);
    }

    private Map<String, List<JournalLine>> loadLines(String company, String number) {
        Map<String, List<JournalLine>> out = new LinkedHashMap<>();
        String sql = "SELECT entry_number, account_code, debit, credit, memo, txn_currency, txn_debit, txn_credit, rate, "
                + "group_debit, group_credit, partner_id, cost_centre, profit_centre, segment, project_code, wbs_code FROM fi.journal_line WHERE company_code = ?"
                + (number == null ? "" : " AND entry_number = ?")
                + " ORDER BY entry_number, line_no";
        jdbc.query(sql, rs -> {
            out.computeIfAbsent(rs.getString("entry_number"), k -> new ArrayList<>())
                    .add(new JournalLine(rs.getString("account_code").trim(), rs.getLong("debit"), rs.getLong("credit"),
                            rs.getString("memo"), rs.getString("txn_currency").trim(), rs.getLong("txn_debit"),
                            rs.getLong("txn_credit"), rs.getBigDecimal("rate"), rs.getLong("group_debit"),
                            rs.getLong("group_credit"), rs.getString("partner_id"),
                            com.alphaxine.alphavyne.fi.api.LineDimensions.of(rs.getString("cost_centre"), rs.getString("profit_centre"), rs.getString("segment"), rs.getString("project_code"), rs.getString("wbs_code"))));
        }, number == null ? new Object[] {company} : new Object[] {company, number});
        return out;
    }

    private static JournalEntry entryFrom(ResultSet rs, Map<String, List<JournalLine>> lines) throws SQLException {
        String number = rs.getString("number");
        return new JournalEntry(
                rs.getString("company_code"),
                rs.getLong("seq"),
                number,
                rs.getObject("entry_date", LocalDate.class),
                rs.getString("period_id").trim(),
                rs.getInt("fy"),
                EntryType.valueOf(rs.getString("type")),
                EntryScope.valueOf(rs.getString("scope")),
                rs.getString("narration"),
                rs.getString("reference"),
                rs.getString("local_currency").trim(),
                rs.getString("group_currency").trim(),
                List.copyOf(lines.getOrDefault(number, List.of())),
                rs.getString("posted_by"),
                rs.getObject("posted_at", OffsetDateTime.class).toInstant(),
                rs.getString("reversal_of"),
                rs.getString("prev_hash"),
                rs.getString("hash"),
                rs.getInt("hash_version"));
    }

    @Override
    public Map<String, String> reversals(String company) {
        Map<String, String> out = new LinkedHashMap<>();
        jdbc.query("SELECT reversal_of, number FROM fi.journal_entry WHERE company_code = ? AND reversal_of IS NOT NULL",
                rs -> { out.put(rs.getString("reversal_of"), rs.getString("number")); }, company);
        return out;
    }

    // ---- aggregates -----------------------------------------------------------------------------

    private static final String LEDGER_JOIN =
            " FROM fi.journal_line l JOIN fi.journal_entry e ON e.company_code = l.company_code AND e.number = l.entry_number "
                    + "WHERE e.company_code = ? AND (e.scope = 'ALL' OR e.scope = ?)";

    @Override
    public Map<String, Balance> balances(String company, Ledger ledger, LocalDate from, LocalDate to, Basis basis, boolean includeClosing) {
        String d = basis == Basis.GROUP ? "l.group_debit" : "l.debit";
        String c = basis == Basis.GROUP ? "l.group_credit" : "l.credit";
        StringBuilder sql = new StringBuilder("SELECT l.account_code AS code, SUM(" + d + ") AS d, SUM(" + c + ") AS c")
                .append(LEDGER_JOIN);
        List<Object> args = new ArrayList<>(List.of(company, ledger.name()));
        if (!includeClosing) sql.append(" AND e.type <> 'CLOSING'");
        if (from != null) { sql.append(" AND e.entry_date >= ?"); args.add(from); }
        if (to != null) { sql.append(" AND e.entry_date <= ?"); args.add(to); }
        sql.append(" GROUP BY l.account_code");

        Map<String, Balance> out = new LinkedHashMap<>();
        jdbc.query(sql.toString(),
                rs -> { out.put(rs.getString("code").trim(), new Balance(rs.getLong("d"), rs.getLong("c"))); },
                args.toArray());
        return out;
    }

    @Override
    public List<DimBalance> dimensionBalances(String company, Ledger ledger, LocalDate from, LocalDate to, boolean includeClosing) {
        StringBuilder sql = new StringBuilder("SELECT l.account_code AS code, l.cost_centre AS cc, l.profit_centre AS pc, l.segment AS sg, l.project_code AS pr, l.wbs_code AS wb, "
                + "SUM(l.debit) AS d, SUM(l.credit) AS c").append(LEDGER_JOIN);
        List<Object> args = new ArrayList<>(List.of(company, ledger.name()));
        if (!includeClosing) sql.append(" AND e.type <> 'CLOSING'");
        if (from != null) { sql.append(" AND e.entry_date >= ?"); args.add(from); }
        if (to != null) { sql.append(" AND e.entry_date <= ?"); args.add(to); }
        sql.append(" GROUP BY l.account_code, l.cost_centre, l.profit_centre, l.segment, l.project_code, l.wbs_code ORDER BY l.account_code");
        List<DimBalance> out = new ArrayList<>();
        jdbc.query(sql.toString(), rs -> {
            out.add(new DimBalance(rs.getString("code").trim(),
                    com.alphaxine.alphavyne.fi.api.LineDimensions.of(rs.getString("cc"), rs.getString("pc"), rs.getString("sg"), rs.getString("pr"), rs.getString("wb")),
                    rs.getLong("d"), rs.getLong("c")));
        }, args.toArray());
        return out;
    }

    @Override
    public Map<String, Balance> txnBalances(String company, Ledger ledger, String currency, LocalDate to) {
        StringBuilder sql = new StringBuilder("SELECT l.account_code AS code, SUM(l.txn_debit) AS d, SUM(l.txn_credit) AS c").append(LEDGER_JOIN).append(" AND l.txn_currency = ?");
        List<Object> args = new ArrayList<>(List.of(company, ledger.name(), currency));
        if (to != null) { sql.append(" AND e.entry_date <= ?"); args.add(to); }
        sql.append(" GROUP BY l.account_code");
        Map<String, Balance> out = new LinkedHashMap<>();
        jdbc.query(sql.toString(), rs -> { out.put(rs.getString("code").trim(), new Balance(rs.getLong("d"), rs.getLong("c"))); }, args.toArray());
        return out;
    }

    @Override
    public Map<String, Balance> scopeBalances(String company, EntryScope scope, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder("SELECT l.account_code AS code, SUM(l.debit) AS d, SUM(l.credit) AS c "
                + "FROM fi.journal_line l JOIN fi.journal_entry e ON e.company_code = l.company_code AND e.number = l.entry_number "
                + "WHERE e.company_code = ? AND e.scope = ? AND e.type <> 'CLOSING'");
        List<Object> args = new ArrayList<>(List.of(company, scope.name()));
        if (from != null) { sql.append(" AND e.entry_date >= ?"); args.add(from); }
        if (to != null) { sql.append(" AND e.entry_date <= ?"); args.add(to); }
        sql.append(" GROUP BY l.account_code");
        Map<String, Balance> out = new LinkedHashMap<>();
        jdbc.query(sql.toString(),
                rs -> { out.put(rs.getString("code").trim(), new Balance(rs.getLong("d"), rs.getLong("c"))); },
                args.toArray());
        return out;
    }

    @Override
    public long openingNet(String company, Ledger ledger, String account, LocalDate before) {
        Long v = jdbc.queryForObject(
                "SELECT COALESCE(SUM(l.debit - l.credit), 0)" + LEDGER_JOIN
                        + " AND l.account_code = ? AND e.entry_date < ?",
                Long.class, company, ledger.name(), account, before);
        return v == null ? 0L : v;
    }

    @Override
    public List<LedgerLine> ledgerLines(String company, Ledger ledger, String account, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder(
                "SELECT e.entry_date, e.seq, e.number, e.narration, l.memo, l.debit, l.credit")
                .append(LEDGER_JOIN).append(" AND l.account_code = ?");
        List<Object> args = new ArrayList<>(List.of(company, ledger.name(), account));
        if (from != null) { sql.append(" AND e.entry_date >= ?"); args.add(from); }
        if (to != null) { sql.append(" AND e.entry_date <= ?"); args.add(to); }
        sql.append(" ORDER BY e.entry_date, e.seq, l.line_no");

        return jdbc.query(sql.toString(),
                (rs, n) -> new LedgerLine(rs.getObject("entry_date", LocalDate.class), rs.getLong("seq"),
                        rs.getString("number"), rs.getString("narration"), rs.getString("memo"),
                        rs.getLong("debit"), rs.getLong("credit")),
                args.toArray());
    }

    // ---- year-end ----------------------------------------------------------------------------------

    @Override
    public List<FiscalYearClose> closes(String company) {
        return jdbc.query("SELECT company_code, fy, closed_at, closed_by, retained_earnings_account, closing_entries "
                        + "FROM fi.fiscal_year_close WHERE company_code = ? ORDER BY fy",
                (rs, n) -> new FiscalYearClose(rs.getString("company_code"), rs.getInt("fy"),
                        rs.getObject("closed_at", OffsetDateTime.class).toInstant(), rs.getString("closed_by"),
                        rs.getString("retained_earnings_account").trim(), rs.getString("closing_entries")), company);
    }

    @Override
    public void insertFiscalYearClose(FiscalYearClose c, List<CarryRow> carryForward) {
        jdbc.update("INSERT INTO fi.fiscal_year_close (company_code, fy, closed_at, closed_by, retained_earnings_account, closing_entries) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                c.companyCode(), c.fy(), OffsetDateTime.ofInstant(c.closedAt(), ZoneOffset.UTC), c.closedBy(),
                c.retainedEarningsAccount(), c.closingEntries());
        List<Object[]> batch = new ArrayList<>();
        for (CarryRow r : carryForward) batch.add(new Object[] {c.companyCode(), c.fy(), r.ledger(), r.account(), r.debit(), r.credit()});
        if (!batch.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO fi.carry_forward (company_code, fy, ledger, account_code, debit, credit) VALUES (?, ?, ?, ?, ?, ?)", batch);
        }
    }

    @Override
    public List<CarryRow> carryForward(String company, int fy, Ledger ledger) {
        return jdbc.query("SELECT ledger, account_code, debit, credit FROM fi.carry_forward WHERE company_code = ? AND fy = ? AND ledger = ? "
                        + "ORDER BY account_code",
                (rs, n) -> new CarryRow(rs.getString("ledger"), rs.getString("account_code").trim(), rs.getLong("debit"), rs.getLong("credit")),
                company, fy, ledger.name());
    }

    // ---- audit -----------------------------------------------------------------------------------

    @Override
    public void addAudit(AuditRecord r) {
        jdbc.update("INSERT INTO fi.audit_log (at, username, action, detail) VALUES (?, ?, ?, ?)",
                OffsetDateTime.ofInstant(r.at(), ZoneOffset.UTC), r.user(), r.action(), r.detail());
    }

    @Override
    public List<AuditRecord> audit() {
        return jdbc.query("SELECT at, username, action, detail FROM fi.audit_log ORDER BY id",
                (rs, n) -> new AuditRecord(rs.getObject("at", OffsetDateTime.class).toInstant(),
                        rs.getString("username"), rs.getString("action"), rs.getString("detail")));
    }

    private static String trimOrNull(String s) {
        return s == null ? null : s.trim();
    }
}
