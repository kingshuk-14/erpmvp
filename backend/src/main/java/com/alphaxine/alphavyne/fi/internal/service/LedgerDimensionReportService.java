package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.LedgerDimensionQueries;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.LineDimensions.Kind;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Reports of the ledger by dimension (A-1300): trial balance and profit and loss by profit centre, segment, project, WBS element, cost centre and practice, with a CSV export. Read-only.
 * Lines posted without the dimension are shown as {@value #NONE}, so every report adds up to the ledger (the total of all rows equals the total of the ordinary report) and nothing is
 * left out silently. Year-end closing entries carry no dimension and are left out: the report is the movement of the range.
 */
@Service
public class LedgerDimensionReportService implements LedgerDimensionQueries {
    public static final String NONE = "(none)";
    public static final String LABEL = "Management information from the ledger dimensions of each journal line (approval A-1300). Lines posted without the dimension (before the switch was turned on, or with no value) are shown as (none); year-end closing entries are not included.";

    private final LedgerStore store;
    private final ConfigApi config;

    public LedgerDimensionReportService(LedgerStore store, ConfigApi config) { this.store = store; this.config = config; }

    @Override public boolean enabled(String companyCode) { return config.bool(FiLedgerDims.CFG_ENABLED, companyCode); }

    /** The dimension a report groups by: a field name, or "practice" = the dimension fi.ledger.dimensions.practice_dimension names (profit centre by default). */
    public Kind by(String company, String by) {
        if (by == null || by.isBlank()) throw new LedgerException("Give the dimension to group by: costCentre, profitCentre, segment, project, wbs or practice.");
        if (by.equals("practice")) {
            String p = config.string(FiLedgerDims.CFG_PRACTICE, company);
            Kind k = p == null || p.isBlank() ? Kind.PROFIT_CENTRE : Kind.ofField(p.trim());
            if (k != Kind.PROFIT_CENTRE && k != Kind.SEGMENT) throw new LedgerException("fi.ledger.dimensions.practice_dimension must be profitCentre or segment.");
            return k;
        }
        Kind k = Kind.ofField(by);
        if (k == null) throw new LedgerException("Unknown dimension '" + by + "'; use costCentre, profitCentre, segment, project, wbs or practice.");
        return k;
    }

    private Company company(String code) { return store.company(code).orElseThrow(() -> new LedgerException("Company code " + code + " is not set up in Finance.")); }

    private Map<String, Account> accounts() { Map<String, Account> m = new HashMap<>(); store.accounts().forEach(a -> m.put(a.code(), a)); return m; }

    private static String key(LineDimensions d, Kind k) { String v = LineDimensions.value(d, k); return v == null ? NONE : v; }

    public record PlRow(String value, long income, long expense, long profit) {}

    public record ProfitAndLoss(String companyCode, String currency, String by, String dimension, LocalDate from, LocalDate to, boolean enabled, List<PlRow> rows, long totalIncome, long totalExpense, long totalProfit,
                                boolean tiesToLedger, String note) {}

    /** Income, expense and profit per value of the dimension. The totals are compared with the ledger's own balances of the range, so a report that does not tie says so. */
    public ProfitAndLoss profitAndLoss(String company, Ledger ledger, LocalDate from, LocalDate to, String by) {
        Company co = company(company);
        Kind k = by(company, by);
        Map<String, Account> accounts = accounts();
        Map<String, long[]> rows = new TreeMap<>();   // value -> {income, expense}
        for (LedgerStore.DimBalance b : store.dimensionBalances(company, ledger, from, to, false)) {
            Account a = accounts.get(b.account());
            if (a == null || (a.type() != AccountType.INCOME && a.type() != AccountType.EXPENSE)) continue;
            long[] r = rows.computeIfAbsent(key(b.dims(), k), x -> new long[2]);
            if (a.type() == AccountType.INCOME) r[0] += b.credit() - b.debit(); else r[1] += b.debit() - b.credit();
        }
        List<PlRow> out = new ArrayList<>();
        long ti = 0, te = 0;
        for (var e : rows.entrySet()) { out.add(new PlRow(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[0] - e.getValue()[1])); ti += e.getValue()[0]; te += e.getValue()[1]; }
        long li = 0, le = 0;
        for (var e : store.balances(company, ledger, from, to, LedgerStore.Basis.LOCAL, false).entrySet()) {
            Account a = accounts.get(e.getKey());
            if (a == null) continue;
            if (a.type() == AccountType.INCOME) li += e.getValue().credit() - e.getValue().debit();
            else if (a.type() == AccountType.EXPENSE) le += e.getValue().debit() - e.getValue().credit();
        }
        return new ProfitAndLoss(company, co.localCurrency(), by, k.field(), from, to, enabled(company), out, ti, te, ti - te, ti == li && te == le, LABEL);
    }

    public record TbRow(String value, String account, String name, AccountType type, long debit, long credit) {}

    public record TrialBalance(String companyCode, String currency, String by, String dimension, LocalDate from, LocalDate asOf, boolean enabled, List<TbRow> rows, long totalDebit, long totalCredit, boolean balanced,
                               boolean tiesToLedger, String note) {}

    /** Net balance per dimension value and account (debit or credit side as in the trial balance); {@code value} limits the report to one value ("(none)" = lines without it). */
    public TrialBalance trialBalance(String company, Ledger ledger, LocalDate from, LocalDate asOf, String by, String value) {
        Company co = company(company);
        Kind k = by(company, by);
        Map<String, Account> accounts = accounts();
        Map<String, long[]> sums = new TreeMap<>();   // value|account -> {debit, credit}
        for (LedgerStore.DimBalance b : store.dimensionBalances(company, ledger, from, asOf, false)) {
            String v = key(b.dims(), k);
            if (value != null && !value.isBlank() && !value.equals(v)) continue;
            long[] r = sums.computeIfAbsent(v + "|" + b.account(), x -> new long[2]);
            r[0] += b.debit(); r[1] += b.credit();
        }
        List<TbRow> rows = new ArrayList<>();
        long td = 0, tc = 0;
        for (var e : sums.entrySet()) {
            int i = e.getKey().lastIndexOf('|');
            String v = e.getKey().substring(0, i), code = e.getKey().substring(i + 1);
            Account a = accounts.get(code);
            long net = e.getValue()[0] - e.getValue()[1];
            long d = Math.max(net, 0), c = Math.max(-net, 0);
            rows.add(new TbRow(v, code, a == null ? "" : a.name(), a == null ? null : a.type(), d, c));
            td += d; tc += c;
        }
        // tie: the sum of the net balances of all rows (no value filter) equals the ledger's own net by account
        boolean ties = true;
        if (value == null || value.isBlank()) {
            Map<String, Long> net = new HashMap<>();
            for (var e : sums.entrySet()) net.merge(e.getKey().substring(e.getKey().lastIndexOf('|') + 1), e.getValue()[0] - e.getValue()[1], Long::sum);
            Map<String, LedgerStore.Balance> led = store.balances(company, ledger, from, asOf, LedgerStore.Basis.LOCAL, false);
            for (var e : led.entrySet()) if (net.getOrDefault(e.getKey(), 0L) != e.getValue().debit() - e.getValue().credit()) ties = false;
            for (var e : net.entrySet()) if (!led.containsKey(e.getKey()) && e.getValue() != 0) ties = false;
        }
        return new TrialBalance(company, co.localCurrency(), by, k.field(), from, asOf, enabled(company), rows, td, tc, td == tc || value != null && !value.isBlank(), ties, LABEL);
    }

    public String profitAndLossCsv(ProfitAndLoss p) {
        StringBuilder sb = new StringBuilder("company,dimension,from,to,value,income,expense,profit\n");
        for (PlRow r : p.rows()) sb.append(csv(p.companyCode())).append(',').append(csv(p.dimension())).append(',').append(p.from()).append(',').append(p.to()).append(',').append(csv(r.value())).append(',').append(r.income()).append(',').append(r.expense()).append(',').append(r.profit()).append('\n');
        sb.append(csv(p.companyCode())).append(',').append(csv(p.dimension())).append(',').append(p.from()).append(',').append(p.to()).append(",TOTAL,").append(p.totalIncome()).append(',').append(p.totalExpense()).append(',').append(p.totalProfit()).append('\n');
        return sb.toString();
    }

    public String trialBalanceCsv(TrialBalance t) {
        StringBuilder sb = new StringBuilder("company,dimension,from,as_of,value,account,name,debit,credit\n");
        for (TbRow r : t.rows()) sb.append(csv(t.companyCode())).append(',').append(csv(t.dimension())).append(',').append(t.from() == null ? "" : t.from()).append(',').append(t.asOf() == null ? "" : t.asOf()).append(',').append(csv(r.value())).append(',').append(csv(r.account())).append(',').append(csv(r.name())).append(',').append(r.debit()).append(',').append(r.credit()).append('\n');
        return sb.toString();
    }

    /** Quotes a field; a leading = + - @ is neutralised so a spreadsheet does not run a dimension code as a formula. */
    public static String csv(String s) {
        if (s == null) return "";
        String v = !s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0 && !s.equals(NONE) ? "'" + s : s;
        return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    // ---- for Controlling ------------------------------------------------------------------------------------------

    @Override
    public Map<String, Map<String, Long>> expenseMovementByCostCentre(String companyCode, LocalDate from, LocalDate to) {
        Map<String, Account> accounts = accounts();
        Map<String, Map<String, Long>> out = new LinkedHashMap<>();
        for (LedgerStore.DimBalance b : store.dimensionBalances(companyCode, Ledger.IND_AS, from, to, false)) {
            Account a = accounts.get(b.account());
            if (a == null || a.type() != AccountType.EXPENSE) continue;
            String cc = b.dims() == null || b.dims().costCentre() == null ? "" : b.dims().costCentre();
            out.computeIfAbsent(cc, x -> new TreeMap<>()).merge(b.account(), b.debit() - b.credit(), Long::sum);
        }
        out.values().forEach(m -> m.values().removeIf(v -> v == 0));
        out.values().removeIf(Map::isEmpty);
        return out;
    }
}
