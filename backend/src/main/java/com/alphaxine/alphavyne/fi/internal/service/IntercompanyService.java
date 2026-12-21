package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Intercompany accounting and elimination for group consolidation (FI-010). Business partners that stand for a group company are mapped to it (reference data IC_PARTNER).
 * An elimination run reconciles, per company pair and transaction currency, what company A has open as receivable from B against what B has open as payable to A, and
 * eliminates the matched amount (the smaller side); a difference is reported, never forced. Eliminations are consolidation adjustments held on the run, in the group
 * currency: they are not posted to any company ledger, so company books and their hash chains are untouched. The consolidated trial balance adds the companies' group-currency
 * trial balances and applies the released eliminations.
 */
@Service
public class IntercompanyService {
    private final RecordStores stores;
    private final SubledgerService subledger;
    private final LedgerStore ledger;
    private final FxConverter fx;

    public IntercompanyService(RecordStores stores, SubledgerService subledger, LedgerStore ledger, FxConverter fx) {
        this.stores = stores;
        this.subledger = subledger;
        this.ledger = ledger;
        this.fx = fx;
    }

    private static List<String> companies(Doc d) {
        List<String> out = new ArrayList<>();
        for (String c : String.valueOf(Data.str(d.data(), "companyCodes")).split(",")) if (!c.isBlank()) out.add(c.trim());
        return out;
    }

    public Doc beforeSave(Doc d) {
        List<String> cs = companies(d);
        List<String> errors = new ArrayList<>();
        if (cs.isEmpty()) errors.add("Name at least one group company (a single-entity group has no pairs to eliminate: the run then reports nothing to eliminate).");
        if (cs.stream().distinct().count() != cs.size()) errors.add("A company is named twice.");
        for (String c : cs) {
            Company co = ledger.company(c).orElse(null);
            if (co == null) errors.add("Company code " + c + " is not set up in Finance.");
            else if (!co.groupCurrency().equals(Data.str(d.data(), "groupCurrency"))) errors.add("Company " + c + " reports in group currency " + co.groupCurrency() + ", not " + Data.str(d.data(), "groupCurrency") + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc onTransition(Doc d, String action) {
        return "calculate".equals(action) ? calculate(d) : d;
    }

    private Map<String, String> partnerMap() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Doc r : stores.of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + FiExt.IC_PARTNER).status("ACTIVE").limit(5000))) m.put(r.number(), Data.str(r.data(), "companyCode"));
        return m;
    }

    /** Open residuals per counterpart company and transaction currency: [residualTxn, residualLocal]; also remembers the reconciliation account. */
    private Map<String, long[]> exposure(String company, String type, LocalDate asOf, Map<String, String> partners, Map<String, String> account) {
        Map<String, long[]> out = new TreeMap<>();
        for (OpenItem i : subledger.openItems(company, type, null, true)) {
            String other = partners.get(i.partnerId());
            if (other == null || i.itemDate().isAfter(asOf)) continue;
            String key = other + "|" + i.currency();
            long[] a = out.computeIfAbsent(key, k -> new long[2]);
            a[0] += i.residualTxn(); a[1] += i.residualLocal();
            account.put(key, i.accountCode());
        }
        return out;
    }

    private Doc calculate(Doc d) {
        List<String> cs = companies(d);
        LocalDate asOf = LocalDate.parse(Data.str(d.data(), "asOf"));
        String group = Data.str(d.data(), "groupCurrency");
        Map<String, String> partners = partnerMap();
        // FI-010 (pilot decision): the engine stays and runs with no partner configured; it then has nothing to eliminate and says so (built, not exercised), it does not fail.
        List<Object> pairs = new ArrayList<>(), entries = new ArrayList<>();
        long unmatched = 0;
        for (String a : cs) for (String b : cs) {
            if (a.equals(b)) continue;
            Map<String, String> arAcc = new LinkedHashMap<>(), apAcc = new LinkedHashMap<>();
            Map<String, long[]> recv = exposure(a, "AR", asOf, partners, arAcc), pay = exposure(b, "AP", asOf, partners, apAcc);
            java.util.Set<String> currencies = new java.util.TreeSet<>();
            recv.keySet().stream().filter(k -> k.startsWith(b + "|")).forEach(k -> currencies.add(k.substring(b.length() + 1)));
            pay.keySet().stream().filter(k -> k.startsWith(a + "|")).forEach(k -> currencies.add(k.substring(a.length() + 1)));
            for (String cur : currencies) {
                long r = recv.getOrDefault(b + "|" + cur, new long[2])[0], p = pay.getOrDefault(a + "|" + cur, new long[2])[0];
                long elim = Math.min(r, p);
                long diff = Math.abs(r - p);
                if (diff != 0) unmatched++;
                long groupAmount = 0;
                if (elim > 0) {
                    BigDecimal rate = fx.rate(cur, group, asOf);
                    groupAmount = fx.convert(elim, cur, group, rate);
                    entries.add(Data.mapOf("company", b, "account", apAcc.get(a + "|" + cur), "side", "DEBIT", "amount", groupAmount, "text", "Eliminate payable to " + a));
                    entries.add(Data.mapOf("company", a, "account", arAcc.get(b + "|" + cur), "side", "CREDIT", "amount", groupAmount, "text", "Eliminate receivable from " + b));
                }
                pairs.add(Data.mapOf("receivableCompany", a, "payableCompany", b, "currency", cur, "receivable", r, "payable", p, "eliminated", elim, "difference", diff, "eliminatedGroup", groupAmount, "status", diff == 0 ? "MATCHED" : "DIFFERENCE"));
            }
        }
        Doc out = d.put("pairs", pairs).put("entries", entries).put("unmatched", unmatched).put("calculatedAsOf", asOf.toString());
        if (partners.isEmpty()) out = out.put("noPartners", true).put("note", "No intercompany partners are configured (Admin Console, Reference data, Intercompany partners), so there is nothing to eliminate. The engine is built and has not been exercised against real intercompany balances.");
        else out = out.put("noPartners", false).put("note", null);
        return out;
    }

    // ---- consolidated trial balance ----------------------------------------------------------------------------------------------------

    /** The group-currency trial balances of the run's companies added up, with the run's eliminations applied. */
    public Map<String, Object> consolidatedTrialBalance(String run) {
        Doc d = stores.of("fi").find(FiExt.ICELIM, run).orElseThrow(() -> new PlatformException.NotFound("Elimination run " + run + " not found."));
        if (!List.of("CALCULATED", "RELEASED").contains(d.status())) throw new PlatformException.Conflict("Run " + run + " is " + d.status() + "; calculate it first.");
        LocalDate asOf = LocalDate.parse(Data.str(d.data(), "asOf"));
        Map<String, long[]> net = new TreeMap<>();   // account -> [before, eliminations] as debit minus credit
        for (String c : companies(d)) {
            for (var e : ledger.balances(c, Ledger.IND_AS, null, asOf, LedgerStore.Basis.GROUP, true).entrySet()) net.computeIfAbsent(e.getKey(), k -> new long[2])[0] += e.getValue().debit() - e.getValue().credit();
        }
        Object entries = d.data().get("entries");
        if (entries instanceof List<?> l) for (Object o : l) {
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
            long amt = Data.lng(m, "amount");
            net.computeIfAbsent(Data.str(m, "account"), k -> new long[2])[1] += "DEBIT".equals(Data.str(m, "side")) ? amt : -amt;
        }
        List<Object> rows = new ArrayList<>();
        long debit = 0, credit = 0, elimDebit = 0, elimCredit = 0;
        for (var e : net.entrySet()) {
            long total = e.getValue()[0] + e.getValue()[1];
            long dr = Math.max(total, 0), cr = Math.max(-total, 0);
            debit += dr; credit += cr;
            elimDebit += Math.max(e.getValue()[1], 0); elimCredit += Math.max(-e.getValue()[1], 0);
            rows.add(Data.mapOf("account", e.getKey(), "beforeEliminations", e.getValue()[0], "eliminations", e.getValue()[1], "debit", dr, "credit", cr));
        }
        return Data.mapOf("run", run, "status", d.status(), "currency", Data.str(d.data(), "groupCurrency"), "asOf", asOf.toString(), "rows", rows, "totalDebit", debit, "totalCredit", credit, "balanced", debit == credit,
                "eliminationsBalanced", elimDebit == elimCredit, "unmatchedPairs", Data.lng(d.data(), "unmatched"));
    }
}
