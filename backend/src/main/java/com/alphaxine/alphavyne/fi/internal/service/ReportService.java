package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Frameworks;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-side reporting. Response shapes match what the React client renders. Amounts are minor units. */
@Service
@Transactional(readOnly = true)
public class ReportService {

    public record TrialBalanceRow(String code, String name, AccountType type, long debit, long credit) {}

    public record TrialBalance(String companyCode, String currency, List<TrialBalanceRow> rows, long totalDebit, long totalCredit, boolean balanced) {}

    public record GlRow(LocalDate date, String number, String narration, String memo,
                        long debit, long credit, long balance) {}

    public record GeneralLedger(String companyCode, String currency, Account account, long opening, List<GlRow> rows, long closing) {}

    /** t = h | l | c. amount is null for headers. */
    public record StatementRow(String t, String key, String id, String label, Long amount, boolean total) {}

    public record IncomeStatement(String companyCode, String currency, List<StatementRow> rows, Map<String, Long> values, long profit) {}

    public record BsLine(String key, String label, long amount, boolean synthetic) {}

    public record BsBlock(String title, List<BsLine> lines, long total) {}

    public record BalanceSheet(String companyCode, String currency, List<BsBlock> assets, List<BsBlock> equityLiab, long totalAssets,
                               long totalEquityLiab, long profit, boolean balanced, long difference) {}

    private final LedgerStore store;

    public ReportService(LedgerStore store) { this.store = store; }

    private Company company(String code) {
        return store.company(code).orElseThrow(() -> new LedgerException("Company code " + code + " is not set up in Finance."));
    }

    private Map<String, Account> accounts() {
        Map<String, Account> m = new HashMap<>();
        store.accounts().forEach(a -> m.put(a.code(), a));
        return m;
    }

    /** @param group true = amounts in the company's group currency instead of its local currency. */
    public TrialBalance trialBalance(String company, Ledger ledger, LocalDate from, LocalDate asOf, boolean group) {
        Company co = company(company);
        Map<String, Account> accounts = accounts();
        Map<String, LedgerStore.Balance> bal = new TreeMap<>(store.balances(company, ledger, from, asOf,
                group ? LedgerStore.Basis.GROUP : LedgerStore.Basis.LOCAL, true));
        List<TrialBalanceRow> rows = new ArrayList<>();
        long td = 0;
        long tc = 0;
        for (var e : bal.entrySet()) {
            Account a = accounts.get(e.getKey());
            long net = e.getValue().debit() - e.getValue().credit();
            long d = Math.max(net, 0);
            long c = Math.max(-net, 0);
            rows.add(new TrialBalanceRow(a.code(), a.name(), a.type(), d, c));
            td += d;
            tc += c;
        }
        return new TrialBalance(company, group ? co.groupCurrency() : co.localCurrency(), rows, td, tc, td == tc);
    }

    public GeneralLedger generalLedger(String company, Ledger ledger, String code, LocalDate from, LocalDate to) {
        Company co = company(company);
        Account account = accounts().get(code);
        if (account == null) throw new LedgerException("Account " + code + " does not exist.");
        long opening = from == null ? 0 : store.openingNet(company, ledger, code, from);
        long running = opening;
        List<GlRow> rows = new ArrayList<>();
        for (LedgerStore.LedgerLine l : store.ledgerLines(company, ledger, code, from, to)) {
            running += l.debit() - l.credit();
            rows.add(new GlRow(l.date(), l.number(), l.narration(), l.memo(), l.debit(), l.credit(), running));
        }
        return new GeneralLedger(company, co.localCurrency(), account, opening, rows, running);
    }

    /** Natural-signed amount per reporting line (assets/expenses Dr-Cr; others Cr-Dr). */
    Map<String, Long> amountsByLine(String company, Ledger ledger, LocalDate from, LocalDate to, boolean includeClosing) {
        Map<String, Account> accounts = accounts();
        Map<String, Long> out = new HashMap<>();
        for (var e : store.balances(company, ledger, from, to, LedgerStore.Basis.LOCAL, includeClosing).entrySet()) {
            Account a = accounts.get(e.getKey());
            String key = a == null ? null : a.lineFor(ledger);
            if (key == null) continue;
            LedgerStore.Balance b = e.getValue();
            long natural = a.type().debitNormal() ? b.debit() - b.credit() : b.credit() - b.debit();
            out.merge(key, natural, Long::sum);
        }
        return out;
    }

    /** The income statement of a period: year-end closing entries are left out, so a closed year still shows its result. */
    public IncomeStatement incomeStatement(String company, Ledger ledger, LocalDate from, LocalDate to) {
        return incomeStatement(company, ledger, from, to, false);
    }

    private IncomeStatement incomeStatement(String company, Ledger ledger, LocalDate from, LocalDate to, boolean includeClosing) {
        Company co = company(company);
        Frameworks.Definition fw = Frameworks.of(ledger);
        Map<String, Long> values = new LinkedHashMap<>(amountsByLine(company, ledger, from, to, includeClosing));
        List<StatementRow> rows = new ArrayList<>();
        for (Frameworks.Row r : fw.incomeStatement()) {
            switch (r.t()) {
                case "h" -> rows.add(new StatementRow("h", null, null, r.label(), null, false));
                case "l" -> rows.add(new StatementRow("l", r.key(), null, r.label(),
                        values.getOrDefault(r.key(), 0L), false));
                default -> {
                    long amount = 0;
                    for (Frameworks.Term t : r.terms()) amount += t.sign() * values.getOrDefault(t.id(), 0L);
                    values.put(r.id(), amount);
                    rows.add(new StatementRow("c", null, r.id(), r.label(), amount, r.total()));
                }
            }
        }
        return new IncomeStatement(company, co.localCurrency(), rows, values, values.getOrDefault(fw.profitId(), 0L));
    }

    public BalanceSheet balanceSheet(String company, Ledger ledger, LocalDate asOf) {
        Company co = company(company);
        Frameworks.Definition fw = Frameworks.of(ledger);
        Map<String, Long> amts = amountsByLine(company, ledger, null, asOf, true);
        // P&L of years that were not closed yet is shown inside equity as unclosed profit. Closing entries ARE included here, so
        // a closed year's profit sits in retained earnings (via the closing entry) and is not counted twice.
        long profit = incomeStatement(company, ledger, null, asOf, true).profit();

        List<BsBlock> assets = build(fw.assets(), amts, null, 0);
        List<BsBlock> equityLiab = build(fw.equityLiab(), amts, fw.retainedKey(), profit);
        long ta = assets.stream().mapToLong(BsBlock::total).sum();
        long tel = equityLiab.stream().mapToLong(BsBlock::total).sum();
        return new BalanceSheet(company, co.localCurrency(), assets, equityLiab, ta, tel, profit, ta == tel, ta - tel);
    }

    // ---- comparative statements, cash flow, drill-down (FI statements depth) -------------------------------------------------------------

    /** change in basis points of the prior amount; null when the prior amount is zero. */
    private static Long changeBp(long current, long prior) { return prior == 0 ? null : (current - prior) * 10_000L / Math.abs(prior); }

    public record CmpRow(String t, String key, String id, String label, Long amount, Long prior, Long change, Long changeBp, boolean total) {}

    public record ComparativeIncomeStatement(String companyCode, String currency, LocalDate from, LocalDate to, LocalDate priorFrom, LocalDate priorTo, List<CmpRow> rows, long profit, long priorProfit) {}

    public ComparativeIncomeStatement comparativeIncomeStatement(String company, Ledger ledger, LocalDate from, LocalDate to, LocalDate priorFrom, LocalDate priorTo) {
        IncomeStatement cur = incomeStatement(company, ledger, from, to), pri = incomeStatement(company, ledger, priorFrom, priorTo);
        List<CmpRow> rows = new ArrayList<>();
        for (int i = 0; i < cur.rows().size(); i++) {
            StatementRow c = cur.rows().get(i), p = pri.rows().get(i);
            if (c.amount() == null) rows.add(new CmpRow(c.t(), null, null, c.label(), null, null, null, null, false));
            else rows.add(new CmpRow(c.t(), c.key(), c.id(), c.label(), c.amount(), p.amount(), c.amount() - p.amount(), changeBp(c.amount(), p.amount()), c.total()));
        }
        return new ComparativeIncomeStatement(company, cur.currency(), from, to, priorFrom, priorTo, rows, cur.profit(), pri.profit());
    }

    public record CmpBsLine(String key, String label, long amount, long prior, long change, Long changeBp, boolean synthetic) {}

    public record CmpBsBlock(String title, List<CmpBsLine> lines, long total, long priorTotal) {}

    public record ComparativeBalanceSheet(String companyCode, String currency, LocalDate asOf, LocalDate priorAsOf, List<CmpBsBlock> assets, List<CmpBsBlock> equityLiab,
                                          long totalAssets, long priorTotalAssets, long totalEquityLiab, long priorTotalEquityLiab, boolean balanced) {}

    public ComparativeBalanceSheet comparativeBalanceSheet(String company, Ledger ledger, LocalDate asOf, LocalDate priorAsOf) {
        BalanceSheet cur = balanceSheet(company, ledger, asOf), pri = balanceSheet(company, ledger, priorAsOf);
        return new ComparativeBalanceSheet(company, cur.currency(), asOf, priorAsOf, zip(cur.assets(), pri.assets()), zip(cur.equityLiab(), pri.equityLiab()),
                cur.totalAssets(), pri.totalAssets(), cur.totalEquityLiab(), pri.totalEquityLiab(), cur.balanced() && pri.balanced());
    }

    private static List<CmpBsBlock> zip(List<BsBlock> cur, List<BsBlock> pri) {
        List<CmpBsBlock> out = new ArrayList<>();
        for (int i = 0; i < cur.size(); i++) {
            List<CmpBsLine> lines = new ArrayList<>();
            for (int j = 0; j < cur.get(i).lines().size(); j++) {
                BsLine c = cur.get(i).lines().get(j), p = pri.get(i).lines().get(j);
                lines.add(new CmpBsLine(c.key(), c.label(), c.amount(), p.amount(), c.amount() - p.amount(), changeBp(c.amount(), p.amount()), c.synthetic()));
            }
            out.add(new CmpBsBlock(cur.get(i).title(), lines, cur.get(i).total(), pri.get(i).total()));
        }
        return out;
    }

    /** Cash flow presentation class of each balance-sheet line (indicative layout, see DECISIONS 2026-11-25); keys not listed count as operating. */
    private static final Map<String, String> CF_SECTION = Map.ofEntries(
            Map.entry("INVENTORIES", "OPERATING"), Map.entry("TRADE_REC", "OPERATING"), Map.entry("OTHER_CA", "OPERATING"), Map.entry("TRADE_PAY", "OPERATING"),
            Map.entry("OTHER_CL", "OPERATING"), Map.entry("PROV_CL", "OPERATING"), Map.entry("CUR_TAX_LIAB", "OPERATING"),
            Map.entry("G_AR", "OPERATING"), Map.entry("G_INV", "OPERATING"), Map.entry("G_OTHER_CA", "OPERATING"), Map.entry("G_AP", "OPERATING"), Map.entry("G_ACCRUED", "OPERATING"),
            Map.entry("PPE", "INVESTING"), Map.entry("INTANG", "INVESTING"), Map.entry("INTANG_UD", "INVESTING"), Map.entry("NC_INV", "INVESTING"), Map.entry("OTHER_BANK", "INVESTING"),
            Map.entry("G_PPE", "INVESTING"), Map.entry("G_INTANG", "INVESTING"), Map.entry("G_OTHER_NCA", "INVESTING"),
            Map.entry("LT_BORR", "FINANCING"), Map.entry("ST_BORR", "FINANCING"), Map.entry("EQ_SHARE_CAP", "FINANCING"),
            Map.entry("G_STD", "FINANCING"), Map.entry("G_LTD", "FINANCING"), Map.entry("G_COMMON", "FINANCING"), Map.entry("G_APIC", "FINANCING"));
    private static final Set<String> CASH_KEYS = Set.of("CASH", "G_CASH"), DEPRECIATION_KEYS = Set.of("DEP_AMORT", "G_DA");

    public record CfRow(String section, String key, String label, long amount) {}

    public record CashFlow(String companyCode, String currency, LocalDate from, LocalDate to, List<CfRow> rows, long profit, long operating, long investing, long financing,
                           long netChange, long openingCash, long closingCash, boolean reconciled, List<String> notes, String reviewStatus, String reviewLabel) {}

    /** The indirect cash-flow presentation mapping is a default (CF_SECTION); until a chartered accountant has reviewed it nobody may call the statement statutory (FI-012, approval A-304). */
    public static final String CASH_FLOW_REVIEW_STATUS = "NOT_CA_REVIEWED";
    public static final String CASH_FLOW_REVIEW_LABEL = "Management information. The presentation class of each balance-sheet line (operating, investing, financing) is a default mapping that a chartered accountant has not reviewed yet; this is not a statutory cash-flow statement (approval A-304).";

    /** Indirect cash flow statement derived from the movement of every balance-sheet line between {@code from - 1 day} and {@code to}; reconciles to the change of the cash line. */
    public CashFlow cashFlow(String company, Ledger ledger, LocalDate from, LocalDate to) {
        Company co = company(company);
        Frameworks.Definition fw = Frameworks.of(ledger);
        BalanceSheet close = balanceSheet(company, ledger, to);
        BalanceSheet open = from == null ? null : balanceSheet(company, ledger, from.minusDays(1));
        Map<String, Long> c = bsAmounts(close), o = open == null ? new HashMap<>() : bsAmounts(open);
        long profit = incomeStatement(company, ledger, from, to).profit();
        long depreciation = 0;
        Map<String, Long> isv = amountsByLine(company, ledger, from, to, false);
        for (String k : DEPRECIATION_KEYS) depreciation += isv.getOrDefault(k, 0L);
        List<CfRow> rows = new ArrayList<>();
        rows.add(new CfRow("OPERATING", "PROFIT", "Profit for the period", profit));
        if (depreciation != 0) rows.add(new CfRow("OPERATING", "DEPRECIATION", "Add back: depreciation and amortisation (non-cash)", depreciation));
        long operating = profit + depreciation, investing = 0, financing = 0;
        Set<String> assetKeys = new java.util.HashSet<>();
        fw.assets().forEach(b -> b.lines().forEach(l -> assetKeys.add(l.key())));
        Map<String, String> labels = new HashMap<>();
        fw.assets().forEach(b -> b.lines().forEach(l -> labels.put(l.key(), l.label())));
        fw.equityLiab().forEach(b -> b.lines().forEach(l -> labels.put(l.key(), l.label())));
        for (String key : labels.keySet().stream().sorted().toList()) {
            if (CASH_KEYS.contains(key) || key.equals(fw.retainedKey())) continue;
            long delta = c.getOrDefault(key, 0L) - o.getOrDefault(key, 0L);
            long effect = assetKeys.contains(key) ? -delta : delta;
            if (effect == 0) continue;
            String section = CF_SECTION.getOrDefault(key, "OPERATING");
            String verb = effect > 0 ? "Increase in " : "Decrease in ";
            if (section.equals("OPERATING")) { rows.add(new CfRow(section, key, (assetKeys.contains(key) ? (effect < 0 ? "Increase in " : "Decrease in ") : verb) + labels.get(key).toLowerCase(java.util.Locale.ROOT), effect)); operating += effect; }
            else if (section.equals("INVESTING")) { rows.add(new CfRow(section, key, "Movement in " + labels.get(key).toLowerCase(java.util.Locale.ROOT), effect)); investing += effect; }
            else { rows.add(new CfRow(section, key, "Movement in " + labels.get(key).toLowerCase(java.util.Locale.ROOT), effect)); financing += effect; }
        }
        if (depreciation != 0) { rows.add(new CfRow("INVESTING", "DEPRECIATION", "Depreciation charged to fixed assets (non-cash, added back above)", -depreciation)); investing -= depreciation; }
        long equityDelta = c.getOrDefault(fw.retainedKey(), 0L) + c.getOrDefault("__PROFIT__", 0L) - o.getOrDefault(fw.retainedKey(), 0L) - o.getOrDefault("__PROFIT__", 0L);
        long otherEquity = equityDelta - profit;
        if (otherEquity != 0) { rows.add(new CfRow("FINANCING", fw.retainedKey(), "Other movements in equity (capital introduced, dividends, reserves)", otherEquity)); financing += otherEquity; }
        long openingCash = 0, closingCash = 0;
        for (String k : CASH_KEYS) { openingCash += o.getOrDefault(k, 0L); closingCash += c.getOrDefault(k, 0L); }
        long net = operating + investing + financing;
        return new CashFlow(company, co.localCurrency(), from, to, rows, profit, operating, investing, financing, net, openingCash, closingCash, net == closingCash - openingCash,
                List.of("Indirect method derived from balance-sheet movements. The presentation class of each line is a configurable default (indicative, not an Ind AS 7 / ASC 230 certified layout); bank balances other than cash are shown under investing.",
                        "Lines are in the company's local currency; foreign-currency translation effects are not shown separately."), CASH_FLOW_REVIEW_STATUS, CASH_FLOW_REVIEW_LABEL);
    }

    private static Map<String, Long> bsAmounts(BalanceSheet bs) {
        Map<String, Long> m = new HashMap<>();
        for (BsBlock b : bs.assets()) for (BsLine l : b.lines()) m.put(l.key(), l.amount());
        for (BsBlock b : bs.equityLiab()) for (BsLine l : b.lines()) m.put(l.key(), l.amount());
        return m;
    }

    public record DrillRow(String account, String name, long amount) {}

    public record DrillDown(String companyCode, String key, String label, String basis, LocalDate from, LocalDate to, List<DrillRow> rows, long total) {}

    /**
     * The accounts behind one statement line, natural-signed, with the same period/closing rules as the statement itself (income lines: the period without
     * closing entries; balance-sheet lines: cumulative balance up to {@code to}). The total equals the line on the statement.
     */
    public DrillDown drillDown(String company, Ledger ledger, String key, LocalDate from, LocalDate to) {
        company(company);
        Frameworks.Side side = Frameworks.sideOf(ledger, key);
        if (side == null) throw new LedgerException("Statement line " + key + " does not exist in " + ledger + ".");
        Frameworks.Definition fw = Frameworks.of(ledger);
        boolean bs = side == Frameworks.Side.ASSET || side == Frameworks.Side.EQLIAB;
        String label = key;
        for (var b : fw.assets()) for (var l : b.lines()) if (l.key().equals(key)) label = l.label();
        for (var b : fw.equityLiab()) for (var l : b.lines()) if (l.key().equals(key)) label = l.label();
        for (var r : fw.incomeStatement()) if ("l".equals(r.t()) && key.equals(r.key())) label = r.label();
        Map<String, Account> accounts = accounts();
        List<DrillRow> rows = new ArrayList<>();
        long total = 0;
        for (var e : new TreeMap<>(store.balances(company, ledger, bs ? null : from, to, LedgerStore.Basis.LOCAL, bs)).entrySet()) {
            Account a = accounts.get(e.getKey());
            if (a == null || !key.equals(a.lineFor(ledger))) continue;
            long natural = a.type().debitNormal() ? e.getValue().debit() - e.getValue().credit() : e.getValue().credit() - e.getValue().debit();
            if (natural == 0) continue;
            rows.add(new DrillRow(a.code(), a.name(), natural));
            total += natural;
        }
        return new DrillDown(company, key, label, bs ? "BALANCE" : "PERIOD", bs ? null : from, to, rows, total);
    }

    private static List<BsBlock> build(List<Frameworks.Block> blocks, Map<String, Long> amts,
                                       String profitAfterKey, long profit) {
        List<BsBlock> out = new ArrayList<>();
        for (Frameworks.Block b : blocks) {
            List<BsLine> lines = new ArrayList<>();
            for (Frameworks.Line l : b.lines()) {
                lines.add(new BsLine(l.key(), l.label(), amts.getOrDefault(l.key(), 0L), false));
                if (l.key().equals(profitAfterKey)) {
                    lines.add(new BsLine("__PROFIT__", "Profit / (loss) not yet closed to reserves", profit, true));
                }
            }
            out.add(new BsBlock(b.title(), lines, lines.stream().mapToLong(BsLine::amount).sum()));
        }
        return out;
    }

    // ---- Ind AS vs US GAAP reconciliation over the same posting set (FI-006) ---------------------------------------------------------------

    /** Net (debit minus credit) per account: entries for both ledgers, entries for one ledger only, and each ledger's total. {@code difference} = Ind AS minus US GAAP = Ind AS only minus US GAAP only. */
    public record LedgerReconRow(String code, String name, AccountType type, long common, long indAsOnly, long usGaapOnly, long indAs, long usGaap, long difference) {}

    public record ScopedEntry(String number, LocalDate date, String scope, String narration, long amount) {}

    public record LedgerReconciliation(String companyCode, String currency, LocalDate from, LocalDate to, List<LedgerReconRow> rows, long indAsTotal, long usGaapTotal, boolean indAsBalanced, boolean usGaapBalanced,
                                       boolean agreesToTrialBalances, long indAsProfit, long usGaapProfit, long profitDifference, List<ScopedEntry> adjustments, boolean reconciled, List<String> notes) {}

    public static final String RECON_LABEL = "Management information for the chartered accountant to review and sign; it is not a statutory statement (approvals A-303, A-304). Two ledgers only: no group IFRS ledger.";

    /**
     * Shows that the Ind AS and the US GAAP ledger are built from ONE posting set: entries marked for both ledgers (the common part) plus the adjustments marked for one ledger only. Per account
     * the Ind AS total equals common + Ind AS only and the US GAAP total common + US GAAP only; each ledger balances, each agrees to its own trial balance, and the profit difference is the
     * difference of the one-ledger adjustments on income accounts. Closing entries are left out. Local currency.
     */
    public LedgerReconciliation ledgerReconciliation(String company, LocalDate from, LocalDate to) {
        Company co = company(company);
        if (to == null) throw new LedgerException("Give the end of the period.");
        if (from != null && to.isBefore(from)) throw new LedgerException("From must not be after to.");
        Map<String, Account> accounts = accounts();
        Map<String, LedgerStore.Balance> all = store.scopeBalances(company, com.alphaxine.alphavyne.fi.internal.domain.EntryScope.ALL, from, to);
        Map<String, LedgerStore.Balance> ind = store.scopeBalances(company, com.alphaxine.alphavyne.fi.internal.domain.EntryScope.IND_AS, from, to);
        Map<String, LedgerStore.Balance> us = store.scopeBalances(company, com.alphaxine.alphavyne.fi.internal.domain.EntryScope.US_GAAP, from, to);
        Map<String, LedgerStore.Balance> tbInd = store.balances(company, Ledger.IND_AS, from, to, LedgerStore.Basis.LOCAL, false);
        Map<String, LedgerStore.Balance> tbUs = store.balances(company, Ledger.US_GAAP, from, to, LedgerStore.Basis.LOCAL, false);
        java.util.TreeSet<String> codes = new java.util.TreeSet<>();
        codes.addAll(all.keySet()); codes.addAll(ind.keySet()); codes.addAll(us.keySet()); codes.addAll(tbInd.keySet()); codes.addAll(tbUs.keySet());
        List<LedgerReconRow> rows = new ArrayList<>();
        long indTotal = 0, usTotal = 0;
        boolean agrees = true;
        for (String c : codes) {
            long common = net(all.get(c)), i = net(ind.get(c)), u = net(us.get(c));
            long indAs = common + i, usGaap = common + u;
            if (indAs != net(tbInd.get(c)) || usGaap != net(tbUs.get(c))) agrees = false;
            indTotal += indAs; usTotal += usGaap;
            Account a = accounts.get(c);
            rows.add(new LedgerReconRow(c, a == null ? c : a.name(), a == null ? null : a.type(), common, i, u, indAs, usGaap, indAs - usGaap));
        }
        long pi = incomeStatement(company, Ledger.IND_AS, from, to).profit(), pu = incomeStatement(company, Ledger.US_GAAP, from, to).profit();
        List<ScopedEntry> adj = new ArrayList<>();
        for (JournalEntry e : store.entries(company)) {
            if (e.scope() == com.alphaxine.alphavyne.fi.internal.domain.EntryScope.ALL || e.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.CLOSING) continue;
            if ((from != null && e.date().isBefore(from)) || e.date().isAfter(to)) continue;
            adj.add(new ScopedEntry(e.number(), e.date(), e.scope().name(), e.narration(), e.totalDebit()));
        }
        boolean reconciled = indTotal == 0 && usTotal == 0 && agrees;
        return new LedgerReconciliation(company, co.localCurrency(), from, to, rows, indTotal, usTotal, indTotal == 0, usTotal == 0, agrees, pi, pu, pi - pu, adj, reconciled,
                List.of(RECON_LABEL, "Closing entries are left out of both sides. Group-currency and statutory per-entity layouts are not part of this view."));
    }

    private static long net(LedgerStore.Balance b) { return b == null ? 0 : b.debit() - b.credit(); }

    /** CSV of the reconciliation with the label and a blank sign-off block for the chartered accountant. Amounts in minor units. */
    public String ledgerReconciliationCsv(LedgerReconciliation r) {
        StringBuilder b = new StringBuilder();
        b.append("report,\"Ledger reconciliation: Ind AS and US GAAP over one posting set\",company,").append(r.companyCode()).append(",currency,").append(r.currency()).append(",from,").append(r.from() == null ? "" : r.from()).append(",to,").append(r.to()).append('\n');
        b.append("label,\"").append(RECON_LABEL.replace("\"", "\"\"")).append("\"\n");
        b.append("account,name,type,common,ind_as_only,us_gaap_only,ind_as_total,us_gaap_total,difference\n");
        for (LedgerReconRow x : r.rows()) b.append(x.code()).append(",\"").append(x.name() == null ? "" : x.name().replace("\"", "\"\"")).append("\",").append(x.type() == null ? "" : x.type()).append(',').append(x.common()).append(',').append(x.indAsOnly()).append(',')
                .append(x.usGaapOnly()).append(',').append(x.indAs()).append(',').append(x.usGaap()).append(',').append(x.difference()).append('\n');
        b.append("check,\"Ind AS ledger balances\",").append(r.indAsBalanced()).append('\n');
        b.append("check,\"US GAAP ledger balances\",").append(r.usGaapBalanced()).append('\n');
        b.append("check,\"Each ledger agrees to its trial balance\",").append(r.agreesToTrialBalances()).append('\n');
        b.append("profit,\"Ind AS\",").append(r.indAsProfit()).append(",\"US GAAP\",").append(r.usGaapProfit()).append(",difference,").append(r.profitDifference()).append('\n');
        b.append("result,\"").append(r.reconciled() ? "RECONCILED" : "DOES NOT RECONCILE").append("\"\n");
        for (ScopedEntry e : r.adjustments()) b.append("adjustment,").append(e.number()).append(',').append(e.date()).append(',').append(e.scope()).append(",\"").append(e.narration() == null ? "" : e.narration().replace("\"", "\"\"")).append("\",").append(e.amount()).append('\n');
        b.append("sign-off,\"Prepared by (name)\",,\"Date\",\n");
        b.append("sign-off,\"Reviewed by chartered accountant (name, membership number)\",,\"Date\",\n");
        b.append("sign-off,\"Signature\",,,\n");
        return b.toString();
    }
}
