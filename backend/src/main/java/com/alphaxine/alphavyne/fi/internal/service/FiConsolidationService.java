package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.api.FiW3Group;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Rule-based eliminations on top of an intercompany elimination run (FI-141): income against expense and investment against equity, from the group-currency ledgers of the run's companies at the run's date. Report only,
 * like the run's own entries: nothing is posted to a company ledger. Differences are shown, never absorbed silently. Fails closed on a rule with a missing account or share.
 */
@Component
public class FiConsolidationService {
    private final RecordStores stores;
    private final IntercompanyService ic;
    private final LedgerStore ledger;
    private final ConfigApi config;

    public FiConsolidationService(RecordStores stores, IntercompanyService ic, LedgerStore ledger, ConfigApi config) { this.stores = stores; this.ic = ic; this.ledger = ledger; this.config = config; }

    private long balance(String company, String account, LocalDate asOf) {
        var b = ledger.balances(company, Ledger.IND_AS, null, asOf, LedgerStore.Basis.GROUP, true).get(account);
        return b == null ? 0 : b.debit() - b.credit();
    }

    private static Map<String, Object> entry(String company, String account, boolean debit, long amount, String text) { return Data.mapOf("company", company, "account", account, "side", debit ? "DEBIT" : "CREDIT", "amount", amount, "text", text); }

    private static String req(Doc r, String k) {
        String v = Data.str(r.data(), k);
        if (v == null || v.isBlank()) throw new PlatformException.Conflict("Consolidation rule " + r.number() + " has no " + k + ".");
        return v.trim();
    }

    public Map<String, Object> extended(String run) {
        Doc d = stores.of("fi").find(FiExt.ICELIM, run).orElseThrow(() -> new PlatformException.NotFound("Elimination run " + run + " not found."));
        List<String> cs = new ArrayList<>();
        for (String c : String.valueOf(Data.str(d.data(), "companyCodes")).split(",")) if (!c.isBlank()) cs.add(c.trim());
        if (cs.isEmpty() || !config.bool(FiW3Group.CFG_ELIM, cs.get(0))) throw new PlatformException.Conflict("Consolidation rules are switched off (" + FiW3Group.CFG_ELIM + ").");
        Map<String, Object> base = ic.consolidatedTrialBalance(run);
        LocalDate asOf = LocalDate.parse(Data.str(d.data(), "asOf"));
        List<Map<String, Object>> entries = new ArrayList<>(), notes = new ArrayList<>();
        for (Doc r : W3.refs(stores, FiW3Group.ELIM_RULE)) {
            String kind = req(r, "kind"), a = req(r, "companyA"), b = req(r, "companyB"), accA = req(r, "accountA"), accB = req(r, "accountB");
            if (!cs.contains(a) || !cs.contains(b)) continue;
            if ("PL_PAIR".equals(kind)) {
                long income = -balance(a, accA, asOf), expense = balance(b, accB, asOf);
                long elim = income > 0 && expense > 0 ? Math.min(income, expense) : 0;
                if (elim > 0) { entries.add(entry(a, accA, true, elim, "Eliminate income from " + b + " (" + r.number() + ")")); entries.add(entry(b, accB, false, elim, "Eliminate expense to " + a + " (" + r.number() + ")")); }
                if (income != expense) notes.add(Data.mapOf("rule", r.number(), "difference", Math.abs(income - expense), "income", income, "expense", expense, "message", "Income and expense do not agree; the lower amount is eliminated and the rest stays visible."));
            } else if ("INVESTMENT_EQUITY".equals(kind)) {
                if (r.data().get("ownershipBp") == null) throw new PlatformException.Conflict("Consolidation rule " + r.number() + " has no ownershipBp.");
                long bp = Data.lng(r.data(), "ownershipBp");
                if (bp <= 0 || bp > 10_000) throw new PlatformException.Conflict("Consolidation rule " + r.number() + ": the ownership share is 1 to 10000 basis points.");
                String goodwill = req(r, "goodwillAccount"), nciAcc = bp < 10_000 ? req(r, "nciAccount") : null;
                long inv = balance(a, accA, asOf);
                List<String> equityAccounts = new ArrayList<>();
                for (String x : accB.split(",")) if (!x.isBlank()) equityAccounts.add(x.trim());
                long eq = 0;
                List<Map<String, Object>> eqEntries = new ArrayList<>();
                for (String x : equityAccounts) { long v = -balance(b, x, asOf); eq += v; if (v != 0) eqEntries.add(entry(b, x, v > 0, Math.abs(v), "Eliminate equity of " + b + " (" + r.number() + ")")); }
                if (inv <= 0 || eq <= 0) { notes.add(Data.mapOf("rule", r.number(), "investment", inv, "equity", eq, "message", "The investment (debit) and the equity (credit) must both be positive; nothing eliminated.")); continue; }
                long share = BigDecimal.valueOf(eq).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact();
                long nci = eq - share, diff = inv - share;
                entries.add(entry(a, accA, false, inv, "Eliminate investment in " + b + " (" + r.number() + ")"));
                entries.addAll(eqEntries);
                if (diff != 0) entries.add(entry("GROUP", goodwill, diff > 0, Math.abs(diff), (diff > 0 ? "Goodwill on " : "Capital reserve on ") + b + " (" + r.number() + ")"));
                if (nci > 0) entries.add(entry("GROUP", nciAcc, false, nci, "Non-controlling interest in " + b + " (" + r.number() + ")"));
                notes.add(Data.mapOf("rule", r.number(), "investment", inv, "equity", eq, "shareOfEquity", share, "nonControllingInterest", nci, "differenceToGoodwillOrReserve", diff));
            } else throw new PlatformException.Conflict("Consolidation rule " + r.number() + " has an unknown kind " + kind + ".");
        }
        long dr = 0, cr = 0;
        for (Map<String, Object> e : entries) { if ("DEBIT".equals(e.get("side"))) dr += Data.lng(e, "amount"); else cr += Data.lng(e, "amount"); }
        if (dr != cr) throw new PlatformException.Conflict("The rule eliminations do not balance (" + dr + " debit, " + cr + " credit); no result is given.");
        Map<String, long[]> extra = new TreeMap<>();
        for (Map<String, Object> e : entries) extra.computeIfAbsent(Data.str(e, "account"), k -> new long[1])[0] += "DEBIT".equals(e.get("side")) ? Data.lng(e, "amount") : -Data.lng(e, "amount");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = new ArrayList<>((List<Map<String, Object>>) base.get("rows"));
        Map<String, Map<String, Object>> byAcc = new TreeMap<>();
        for (Map<String, Object> r : rows) byAcc.put(Data.str(r, "account"), new java.util.LinkedHashMap<>(r));
        for (var e : extra.entrySet()) byAcc.computeIfAbsent(e.getKey(), k -> new java.util.LinkedHashMap<>(Data.mapOf("account", k, "beforeEliminations", 0L, "eliminations", 0L, "debit", 0L, "credit", 0L))).merge("ruleEliminations", e.getValue()[0], (x, y) -> y);
        long tdr = 0, tcr = 0;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : byAcc.values()) {
            long total = Data.lng(r, "beforeEliminations") + Data.lng(r, "eliminations") + Data.lng(r, "ruleEliminations");
            r.put("ruleEliminations", Data.lng(r, "ruleEliminations")); r.put("debit", Math.max(total, 0)); r.put("credit", Math.max(-total, 0));
            tdr += Math.max(total, 0); tcr += Math.max(-total, 0);
            out.add(r);
        }
        return Data.mapOf("run", run, "currency", base.get("currency"), "asOf", asOf.toString(), "rows", out, "ruleEntries", entries, "notes", notes, "totalDebit", tdr, "totalCredit", tcr, "balanced", tdr == tcr,
                "limitation", "Report only: nothing is posted. Stock profit, minority share of profit, step acquisitions and currency translation adjustments are not built.");
    }
}
