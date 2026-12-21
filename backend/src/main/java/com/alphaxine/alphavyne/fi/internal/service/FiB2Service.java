package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Wave B2 Finance reads: balance by period of a customer or vendor (FI-066), budget against actual per account (FI-136), regrouping of receivables and payables (FI-046), the cheque register (FI-098)
 * and the draft of a journal from a template (FI-032). Everything here reads; no entry is posted and no open item is changed. The regrouping is a presentation worked out at the key date: it
 * does not post a reclassification (that is approval A-1420).
 */
@Service
public class FiB2Service {
    private final LedgerStore ledger;
    private final SubledgerService subledger;
    private final RecordStores stores;
    private final ConfigApi config;

    public FiB2Service(LedgerStore ledger, SubledgerService subledger, RecordStores stores, ConfigApi config) { this.ledger = ledger; this.subledger = subledger; this.stores = stores; this.config = config; }

    private Company company(String code) { return ledger.company(code).orElseThrow(() -> new PlatformException.Invalid("Company code " + code + " is not set up in Finance.")); }

    // ---- FI-066 balance by period --------------------------------------------------------------------------------------------------------------

    /** Per partner and month of one year (calendar months): opening balance, increases (invoices), decreases (payments, credit notes) and closing. AR: debit minus credit; AP: credit minus debit. Local currency. */
    public Map<String, Object> balanceByPeriod(String company, String type, int year, String partner) {
        if (!"AR".equals(type) && !"AP".equals(type)) throw new PlatformException.Invalid("Balance by period is available for AR and AP.");
        company(company);
        LocalDate from = LocalDate.of(year, 1, 1), to = LocalDate.of(year, 12, 31);
        Map<String, long[]> opening = new TreeMap<>();
        Map<String, long[][]> months = new TreeMap<>();   // partner -> [month][increase, decrease]
        for (OpenItem i : subledger.openItems(company, type, partner == null || partner.isBlank() ? null : partner, false)) {
            if (i.itemDate().isAfter(to)) continue;
            if (i.itemDate().isBefore(from)) { opening.computeIfAbsent(i.partnerId(), k -> new long[1])[0] += i.amountLocal(); continue; }
            long[][] m = months.computeIfAbsent(i.partnerId(), k -> new long[12][2]);
            if (i.amountLocal() >= 0) m[i.itemDate().getMonthValue() - 1][0] += i.amountLocal(); else m[i.itemDate().getMonthValue() - 1][1] += -i.amountLocal();
        }
        List<String> partners = new ArrayList<>(new java.util.TreeSet<>(java.util.stream.Stream.concat(opening.keySet().stream(), months.keySet().stream()).toList()));
        List<Map<String, Object>> rows = new ArrayList<>();
        long[] totalOpen = new long[1], totalIn = new long[1], totalOut = new long[1];
        for (String p : partners) {
            long run = opening.getOrDefault(p, new long[1])[0];
            long[][] m = months.getOrDefault(p, new long[12][2]);
            totalOpen[0] += run;
            List<Map<String, Object>> ms = new ArrayList<>();
            for (int k = 0; k < 12; k++) {
                long op = run; run += m[k][0] - m[k][1]; totalIn[0] += m[k][0]; totalOut[0] += m[k][1];
                ms.add(Data.mapOf("month", String.format("%04d-%02d", year, k + 1), "opening", op, "increase", m[k][0], "decrease", m[k][1], "closing", run));
            }
            rows.add(Data.mapOf("partner", p, "opening", opening.getOrDefault(p, new long[1])[0], "months", ms, "closing", run));
        }
        // flat rows for the screen and CSV: one line per partner and month that has movement or a balance
        List<Map<String, Object>> flat = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            @SuppressWarnings("unchecked") List<Map<String, Object>> ms = (List<Map<String, Object>>) r.get("months");
            for (Map<String, Object> m : ms) if (((Long) m.get("increase")) != 0 || ((Long) m.get("decrease")) != 0 || ((Long) m.get("closing")) != 0) flat.add(Data.mapOf("partner", r.get("partner"), "month", m.get("month"), "opening", m.get("opening"), "increase", m.get("increase"), "decrease", m.get("decrease"), "closing", m.get("closing")));
        }
        return Data.mapOf("company", company, "type", type, "year", (long) year, "currency", company(company).localCurrency(), "rows", flat, "openingTotal", totalOpen[0], "increaseTotal", totalIn[0], "decreaseTotal", totalOut[0], "closingTotal", totalOpen[0] + totalIn[0] - totalOut[0]);
    }

    public String balanceCsv(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder("company,type,partner,month,opening,increase,decrease,closing\n");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        for (Map<String, Object> x : rows) sb.append(r.get("company")).append(',').append(r.get("type")).append(',').append(csv(String.valueOf(x.get("partner")))).append(',').append(x.get("month")).append(',').append(x.get("opening")).append(',').append(x.get("increase")).append(',').append(x.get("decrease")).append(',').append(x.get("closing")).append('\n');
        return sb.toString();
    }

    static String csv(String s) { return s != null && (s.contains(",") || s.contains("\"") || s.contains("\n")) ? "\"" + s.replace("\"", "\"\"") + "\"" : s; }

    // ---- FI-136 budget against actual ------------------------------------------------------------------------------------------------------------

    private List<Doc> budgets(String company, int year) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of("ref." + FiB2.GL_BUDGET).status("ACTIVE").limit(20000)))
            if (company.equals(Data.str(d.data(), "companyCode")) && Data.lng(d.data(), "year") == year) out.add(d);
        return out;
    }

    /**
     * Per account: budget of the fiscal months from..to (1..12, the first month is the company's fiscal year start in the budget year), the ledger movement of the same dates, the variance and the
     * percentage used. Income is shown as credit minus debit, expense and the rest as debit minus credit; the variance is actual minus budget. Without the switch only actuals are shown.
     */
    public Map<String, Object> budgetVsActual(String company, Ledger framework, int year, int fromMonth, int toMonth) {
        Company co = company(company);
        if (fromMonth < 1 || toMonth > 12 || toMonth < fromMonth) throw new PlatformException.Invalid("Give fiscal months from 1 to 12 with the last not before the first.");
        LocalDate start = LocalDate.of(year, co.fyStartMonth(), 1).plusMonths(fromMonth - 1L), end = LocalDate.of(year, co.fyStartMonth(), 1).plusMonths(toMonth).minusDays(1);
        boolean on = config.bool(FiB2.CFG_BUDGET, company);
        Map<String, Long> budget = new TreeMap<>();
        if (on) for (Doc d : budgets(company, year)) {
            long s = 0;
            for (int m = fromMonth; m <= toMonth; m++) s += d.data().get("m" + m) == null ? 0 : Data.lng(d.data(), "m" + m);
            budget.merge(Data.str(d.data(), "account"), s, Long::sum);
        }
        Map<String, Account> accounts = new LinkedHashMap<>();
        for (Account a : ledger.accounts()) accounts.put(a.code(), a);
        Map<String, LedgerStore.Balance> bal = ledger.balances(company, framework, start, end, LedgerStore.Basis.LOCAL, false);
        java.util.Set<String> codes = new java.util.TreeSet<>(budget.keySet());
        bal.forEach((k, v) -> { if (v.debit() != 0 || v.credit() != 0) codes.add(k); });
        List<Map<String, Object>> rows = new ArrayList<>();
        long tb = 0, ta = 0;
        for (String c : codes) {
            Account a = accounts.get(c);
            LedgerStore.Balance b = bal.getOrDefault(c, new LedgerStore.Balance(0, 0));
            boolean credit = a != null && (a.type() == AccountType.INCOME || a.type() == AccountType.LIABILITY || a.type() == AccountType.EQUITY);
            long actual = credit ? b.credit() - b.debit() : b.debit() - b.credit(), bud = budget.getOrDefault(c, 0L);
            boolean pl = a != null && (a.type() == AccountType.INCOME || a.type() == AccountType.EXPENSE);
            if (pl) { ta += credit ? actual : -actual; tb += credit ? bud : -bud; }
            rows.add(Data.mapOf("account", c, "name", a == null ? "(not in the chart)" : a.name(), "type", a == null ? null : a.type().name(), "budget", bud, "actual", actual, "variance", actual - bud, "percentUsedBp", bud == 0 ? null : actual * 10000 / bud));
        }
        return Data.mapOf("company", company, "framework", framework.name(), "year", (long) year, "from", start.toString(), "to", end.toString(), "budgetEnabled", on, "currency", co.localCurrency(), "rows", rows,
                "budgetedResult", tb, "actualResult", ta,
                "note", on ? "Actual is the ledger movement of the same dates, without year-end closing entries. Result = income less expense." : "fi.budget.gl_enabled is off: budgets are not read and only actuals are shown.");
    }

    public String budgetCsv(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder("company,year,from,to,account,name,budget,actual,variance\n");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        for (Map<String, Object> x : rows) sb.append(r.get("company")).append(',').append(r.get("year")).append(',').append(r.get("from")).append(',').append(r.get("to")).append(',').append(csv(String.valueOf(x.get("account")))).append(',').append(csv(String.valueOf(x.get("name")))).append(',').append(x.get("budget")).append(',').append(x.get("actual")).append(',').append(x.get("variance")).append('\n');
        return sb.toString();
    }

    // ---- FI-046 regrouping ---------------------------------------------------------------------------------------------------------------------

    /** Customers with a credit balance and vendors with a debit balance at the key date, and the receivables and payables split into current and non-current by the configured number of days. */
    public Map<String, Object> regrouping(String company, LocalDate asOf) {
        company(company);
        long days = config.number(FiB2.CFG_REGROUP_CURRENT_DAYS, company);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("company", company); out.put("asOf", asOf.toString()); out.put("currentDays", days);
        for (String type : List.of("AR", "AP")) {
            long terms = config.number("AR".equals(type) ? FiConfigKeys.AR_TERMS_DAYS : FiConfigKeys.PAYMENT_TERMS_DAYS, company);
            Map<String, Long> bal = new TreeMap<>();
            long current = 0, nonCurrent = 0;
            for (OpenItem i : subledger.openItems(company, type, null, true)) {
                if (i.itemDate().isAfter(asOf)) continue;
                bal.merge(i.partnerId(), i.residualLocal(), Long::sum);
                if (i.residualLocal() <= 0) continue;
                long due = ChronoUnit.DAYS.between(asOf, i.itemDate().plusDays(terms));
                if (days > 0 && due > days) nonCurrent += i.residualLocal(); else current += i.residualLocal();
            }
            long positive = 0, negative = 0;
            List<Map<String, Object>> reclass = new ArrayList<>();
            for (var e : bal.entrySet()) {
                if (e.getValue() > 0) positive += e.getValue();
                else if (e.getValue() < 0) { negative += e.getValue(); reclass.add(Data.mapOf("partner", e.getKey(), "balance", e.getValue(), "moveTo", "AR".equals(type) ? "OTHER_LIABILITIES (customer credit balance)" : "OTHER_ASSETS (vendor debit balance)")); }
            }
            out.put(type.toLowerCase() + "Gross", positive); out.put(type.toLowerCase() + "Reclass", negative); out.put(type.toLowerCase() + "Net", positive + negative);
            out.put(type.toLowerCase() + "Current", days > 0 ? current : null); out.put(type.toLowerCase() + "NonCurrent", days > 0 ? nonCurrent : null);
            out.put(type.toLowerCase() + "Partners", reclass);
        }
        out.put("note", "Presentation at the key date only; nothing is posted. Balances are those of the sub-ledger open items in company currency. The current and non-current split needs fi.regroup.current_days (0 = no split).");
        return out;
    }

    public String regroupCsv(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder("company,asOf,type,partner,balance,moveTo\n");
        for (String t : List.of("ar", "ap")) {
            @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get(t + "Partners");
            for (Map<String, Object> x : rows) sb.append(r.get("company")).append(',').append(r.get("asOf")).append(',').append(t.toUpperCase()).append(',').append(csv(String.valueOf(x.get("partner")))).append(',').append(x.get("balance")).append(',').append(csv(String.valueOf(x.get("moveTo")))).append('\n');
        }
        return sb.toString();
    }

    // ---- FI-098 cheques ------------------------------------------------------------------------------------------------------------------------

    private Doc lot(String code) { return stores.of("fi").find("ref." + FiB2.CHEQUE_LOT, code).orElse(null); }

    /** Before a cheque is saved: switch, lot, number in range and unused, amount. Sets the number (next free in the lot when blank). */
    public Doc chequeBeforeSave(Doc d, boolean creating) {
        String co = d.companyCode() != null ? d.companyCode() : Data.str(d.data(), "companyCode");
        if (!config.bool(FiB2.CFG_CHEQUES, co)) throw new PlatformException.Invalid("The cheque register is not switched on (fi.cheques.enabled).");
        List<String> errors = new ArrayList<>();
        Doc lot = lot(Data.str(d.data(), "lot"));
        if (lot == null || !"ACTIVE".equals(lot.status())) throw new PlatformException.Invalid("Cheque lot " + Data.str(d.data(), "lot") + " does not exist or is not active.");
        if (!co.equals(Data.str(lot.data(), "companyCode"))) errors.add("The cheque lot belongs to company code " + Data.str(lot.data(), "companyCode") + ".");
        if (Data.lng(d.data(), "amount") <= 0) errors.add("The amount must be positive.");
        long first = Data.lng(lot.data(), "firstNumber"), last = Data.lng(lot.data(), "lastNumber");
        String prefix = Data.str(lot.data(), "prefix") == null ? "" : Data.str(lot.data(), "prefix");
        java.util.Set<Long> taken = new java.util.HashSet<>();
        for (Doc c : stores.of("fi").list(RecordStore.Query.of(FiB2.CHEQUE).limit(50000)))
            if (Data.str(d.data(), "lot").equals(Data.str(c.data(), "lot")) && !c.number().equals(d.number()) && c.data().get("serial") != null) taken.add(Data.lng(c.data(), "serial"));
        long serial;
        String given = Data.str(d.data(), "chequeNumber");
        if (given == null || given.isBlank()) {
            long next = lot.data().get("nextNumber") == null ? first : Math.max(first, Data.lng(lot.data(), "nextNumber"));
            while (taken.contains(next)) next++;
            serial = next;
        } else {
            String digits = given.startsWith(prefix) ? given.substring(prefix.length()) : given;
            try { serial = Long.parseLong(digits.trim()); } catch (NumberFormatException e) { throw new PlatformException.Invalid("The cheque number must be " + prefix + " followed by digits."); }
        }
        if (serial < first || serial > last) errors.add("Cheque number " + serial + " is outside the lot (" + first + " to " + last + ").");
        if (taken.contains(serial)) errors.add("Cheque number " + prefix + serial + " is already used in this lot (a voided leaf is never reused).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("serial", serial).put("chequeNumber", prefix + serial);
    }

    /** Register of a bank account's cheques: counts by status, leaves left in each lot and the list. Also the file of issued (unpresented) cheques for the bank, as CSV rows. */
    public Map<String, Object> chequeRegister(String company, String status) {
        company(company);
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> perLot = new TreeMap<>();
        for (Doc c : stores.of("fi").list(RecordStore.Query.of(FiB2.CHEQUE).limit(50000))) {
            if (!company.equals(c.companyCode())) continue;
            perLot.computeIfAbsent(Data.str(c.data(), "lot"), k -> new long[1])[0]++;
            if (status != null && !status.isBlank() && !status.equals(c.status())) continue;
            rows.add(Data.mapOf("cheque", c.number(), "number", Data.str(c.data(), "chequeNumber"), "lot", Data.str(c.data(), "lot"), "date", Data.str(c.data(), "chequeDate"), "payee", Data.str(c.data(), "payee"), "amount", Data.lng(c.data(), "amount"), "status", c.status(), "reference", Data.str(c.data(), "paymentReference")));
        }
        List<Map<String, Object>> lots = new ArrayList<>();
        for (Doc l : stores.of("fi").list(RecordStore.Query.of("ref." + FiB2.CHEQUE_LOT).limit(5000))) {
            if (!company.equals(Data.str(l.data(), "companyCode"))) continue;
            long size = Data.lng(l.data(), "lastNumber") - Data.lng(l.data(), "firstNumber") + 1, used = perLot.getOrDefault(l.number(), new long[1])[0];
            lots.add(Data.mapOf("lot", l.number(), "bankAccount", Data.str(l.data(), "bankAccount"), "size", size, "used", used, "left", size - used));
        }
        return Data.mapOf("company", company, "lots", lots, "rows", rows);
    }

    public String chequeCsv(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder("cheque,number,lot,date,payee,amount,status\n");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        for (Map<String, Object> x : rows) sb.append(x.get("cheque")).append(',').append(csv(String.valueOf(x.get("number")))).append(',').append(x.get("lot")).append(',').append(x.get("date")).append(',').append(csv(String.valueOf(x.get("payee")))).append(',').append(x.get("amount")).append(',').append(x.get("status")).append('\n');
        return sb.toString();
    }

    // ---- FI-032 journal templates ----------------------------------------------------------------------------------------------------------------

    public Doc templateBeforeSave(Doc d) {
        String co = d.companyCode() != null ? d.companyCode() : Data.str(d.data(), "companyCode");
        if (!config.bool(FiB2.CFG_TEMPLATES, co)) throw new PlatformException.Invalid("Journal templates are not switched on (fi.journal.templates_enabled).");
        List<String> errors = new ArrayList<>();
        long dr = 0, cr = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.size() < 2) errors.add("A template needs at least two lines.");
        Map<String, Account> accounts = new LinkedHashMap<>();
        for (Account a : ledger.accounts()) accounts.put(a.code(), a);
        int n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            Account a = accounts.get(Data.str(l, "account"));
            if (a == null) errors.add("Line " + n + ": account " + Data.str(l, "account") + " does not exist."); else if (a.group()) errors.add("Line " + n + ": account " + a.code() + " is a group account.");
            long x = l.get("debit") == null ? 0 : Data.lng(l, "debit"), y = l.get("credit") == null ? 0 : Data.lng(l, "credit");
            if (x < 0 || y < 0 || (x == 0) == (y == 0)) errors.add("Line " + n + ": give either a debit or a credit amount, not both and not neither.");
            dr += x; cr += y;
        }
        if (dr != cr) errors.add("The template does not balance: debits " + dr + ", credits " + cr + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("totalDebit", dr);
    }

    /** The entry a template gives for a date: lines as in the template. It is a draft for the journal screen; nothing is posted here. */
    public Map<String, Object> templateDraft(String number, LocalDate date) {
        Doc t = stores.of("fi").find(FiB2.JOURNAL_TEMPLATE, number).orElseThrow(() -> new PlatformException.NotFound("Journal template " + number + " does not exist."));
        if (!"ACTIVE".equals(t.status())) throw new PlatformException.Invalid("Journal template " + number + " is not active.");
        return Data.mapOf("template", number, "companyCode", t.companyCode(), "postingDate", date.toString(), "memo", Data.str(t.data(), "memo"), "lines", Data.lines(t.data()), "note", "A draft only: key it in the journal screen (the posting controls, period and limits apply there).");
    }
}
