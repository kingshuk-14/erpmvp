package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.fi.api.ExpenseMovementQueries;
import com.alphaxine.alphavyne.fi.api.LedgerDimensionQueries;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * CO-003: the reconciliation of Controlling with the general ledger. For a company and a date range it sets the posted primary cost-centre actuals (grouped by the ledger account their cost element mirrors)
 * against the ledger movement of the expense accounts, per account and per month. Read-only: nothing is posted, nothing is adjusted. A difference is shown, never explained away: an expense account
 * that no cost element mirrors appears as NOT_IN_CONTROLLING, an element without a mirrored account is listed as unmapped.
 */
@Service
public class ReconciliationService {
    private final RecordStores stores;
    private final ExpenseMovementQueries ledger;
    private final ConfigApi config;
    private final LedgerDimensionQueries dims;

    public ReconciliationService(RecordStores stores, ExpenseMovementQueries ledger, ConfigApi config) { this(stores, ledger, config, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public ReconciliationService(RecordStores stores, ExpenseMovementQueries ledger, ConfigApi config, LedgerDimensionQueries dims) { this.stores = stores; this.ledger = ledger; this.config = config; this.dims = dims; }

    public Map<String, Object> reconcile(String company, LocalDate from, LocalDate to) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: from and to (to not before from).");
        long tolerance = config.number(CoA1.CFG_RECON_TOLERANCE, "*");
        Map<String, String> accountOf = new TreeMap<>();   // cost element -> ledger account
        for (Doc e : stores.of("co").list(RecordStore.Query.of("ref." + CoA1.COST_ELEMENT).status("ACTIVE").limit(5000)))
            if ("PRIMARY".equals(Data.str(e.data(), "category")) && Data.str(e.data(), "glAccount") != null) accountOf.put(e.number(), Data.str(e.data(), "glAccount"));
        Map<String, Map<YearMonth, long[]>> byAccount = new TreeMap<>();   // account -> month -> {ledger, controlling}
        Map<String, Long> unmapped = new TreeMap<>();
        for (Doc a : stores.of("co").list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(100000))) {
            LocalDate d = a.docDate();
            if (d.isBefore(from) || d.isAfter(to)) continue;
            String element = Data.str(a.data(), "costElement");
            String acct = element == null ? null : accountOf.get(element.trim().toUpperCase());
            if (acct == null) { unmapped.merge(element == null ? "(none)" : element, a.amount(), Long::sum); continue; }
            byAccount.computeIfAbsent(acct, k -> new TreeMap<>()).computeIfAbsent(YearMonth.from(d), k -> new long[2])[1] += a.amount();
        }
        // the ledger, month by month, so the report is by account and period
        Map<String, String> names = ledger.accountNames();
        for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
            LocalDate f = m.atDay(1).isBefore(from) ? from : m.atDay(1), t = m.atEndOfMonth().isAfter(to) ? to : m.atEndOfMonth();
            for (Map.Entry<String, Long> e : ledger.expenseMovement(company, f, t).entrySet()) byAccount.computeIfAbsent(e.getKey(), k -> new TreeMap<>()).computeIfAbsent(m, k -> new long[2])[0] += e.getValue();
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long totL = 0, totC = 0; boolean ok = true;
        for (Map.Entry<String, Map<YearMonth, long[]>> e : byAccount.entrySet()) {
            long l = 0, c = 0; List<Map<String, Object>> months = new ArrayList<>();
            for (Map.Entry<YearMonth, long[]> m : e.getValue().entrySet()) {
                l += m.getValue()[0]; c += m.getValue()[1];
                months.add(Data.mapOf("period", m.getKey().toString(), "ledger", m.getValue()[0], "controlling", m.getValue()[1], "difference", m.getValue()[0] - m.getValue()[1]));
            }
            boolean mirrored = accountOf.containsValue(e.getKey());
            String status = !mirrored ? "NOT_IN_CONTROLLING" : Math.abs(l - c) <= tolerance ? "MATCHED" : "DIFFERENCE";
            if (!"MATCHED".equals(status)) ok = false;
            totL += l; totC += c;
            rows.add(Data.mapOf("account", e.getKey(), "name", names.get(e.getKey()), "ledger", l, "controlling", c, "difference", l - c, "status", status, "months", months));
        }
        List<Map<String, Object>> un = new ArrayList<>();
        unmapped.forEach((k, v) -> un.add(Data.mapOf("costElement", k, "amount", v)));
        if (!un.isEmpty()) ok = false;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", company); out.put("from", from.toString()); out.put("to", to.toString()); out.put("tolerance", tolerance);
        out.put("rows", rows); out.put("unmappedCostElements", un); out.put("totalLedger", totL); out.put("totalControlling", totC); out.put("difference", totL - totC); out.put("reconciled", ok);
        if (dims != null && dims.enabled(company)) { Map<String, Object> d = byCostCentre(company, from, to, accountOf, names, tolerance); out.put("byCostCentre", d); if (!Boolean.TRUE.equals(d.get("reconciled"))) out.put("reconciled", false); }
        out.put("note", "Controlling primary actuals are matched to the expense account their cost element mirrors (cost element master). Secondary elements (allocations, activity, settlement) net to zero and are not part of this reconciliation.");
        return out;
    }

    /**
     * A-1300: with ledger dimensions on, the ledger carries the cost centre of each expense line, so the comparison is made per cost centre and account instead of per account only.
     * A ledger expense line without a cost centre is listed on its own (it cannot be tied to any cost centre) and makes the reconciliation fail; a cost-centre actual whose element mirrors no account is already
     * listed as unmapped above. Read-only.
     */
    private Map<String, Object> byCostCentre(String company, LocalDate from, LocalDate to, Map<String, String> accountOf, Map<String, String> names, long tolerance) {
        Map<String, Map<String, long[]>> cells = new TreeMap<>();   // cost centre -> account -> {ledger, controlling}
        for (Doc a : stores.of("co").list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(100000))) {
            LocalDate d = a.docDate();
            if (d.isBefore(from) || d.isAfter(to)) continue;
            String element = Data.str(a.data(), "costElement"), cc = Data.str(a.data(), "costCentre");
            String acct = element == null ? null : accountOf.get(element.trim().toUpperCase());
            if (acct == null || cc == null) continue;
            cells.computeIfAbsent(cc, k -> new TreeMap<>()).computeIfAbsent(acct, k -> new long[2])[1] += a.amount();
        }
        Map<String, Long> withoutCc = new TreeMap<>();
        for (Map.Entry<String, Map<String, Long>> e : dims.expenseMovementByCostCentre(company, from, to).entrySet()) {
            for (Map.Entry<String, Long> m : e.getValue().entrySet()) {
                if (e.getKey().isEmpty()) withoutCc.merge(m.getKey(), m.getValue(), Long::sum);
                else cells.computeIfAbsent(e.getKey(), k -> new TreeMap<>()).computeIfAbsent(m.getKey(), k -> new long[2])[0] += m.getValue();
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        boolean ok = true;
        for (Map.Entry<String, Map<String, long[]>> c : cells.entrySet()) {
            for (Map.Entry<String, long[]> a : c.getValue().entrySet()) {
                long l = a.getValue()[0], k = a.getValue()[1];
                boolean mirrored = accountOf.containsValue(a.getKey());
                String status = !mirrored ? "NOT_IN_CONTROLLING" : Math.abs(l - k) <= tolerance ? "MATCHED" : "DIFFERENCE";
                if (!"MATCHED".equals(status)) ok = false;
                rows.add(Data.mapOf("costCentre", c.getKey(), "account", a.getKey(), "name", names.get(a.getKey()), "ledger", l, "controlling", k, "difference", l - k, "status", status));
            }
        }
        List<Map<String, Object>> un = new ArrayList<>();
        withoutCc.forEach((acct, v) -> un.add(Data.mapOf("account", acct, "name", names.get(acct), "ledger", v)));
        if (!un.isEmpty()) ok = false;
        return Data.mapOf("rows", rows, "ledgerWithoutCostCentre", un, "reconciled", ok,
                "note", "Ledger dimensions are on: each ledger expense line is compared with the Controlling actuals of the same cost centre and account. Ledger expense lines without a cost centre cannot be tied to Controlling and are listed separately.");
    }
}
