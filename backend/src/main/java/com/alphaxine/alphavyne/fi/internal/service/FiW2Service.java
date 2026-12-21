package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Gap wave 2 Finance: FI-135 saved reports over the ledger, FI-009 the income statement by function, FI-020 mass maintenance of accounts and copy of the account assignment, FI-022 the journal number ranges and
 * their gaps. The reports read the ledger as it is (no posting, no change). The two changing functions go through {@link LedgerService} so every account change keeps its checks and its audit entry, and need
 * fi.account.mass_change_enabled.
 */
@Service
public class FiW2Service {
    private final LedgerStore store;
    private final RecordStores stores;
    private final ConfigApi config;
    private final LedgerService ledger;

    public FiW2Service(LedgerStore store, RecordStores stores, ConfigApi config, LedgerService ledger) { this.store = store; this.stores = stores; this.config = config; this.ledger = ledger; }

    // ---- account selections ---------------------------------------------------------------------------------------------------------------

    /** Order of account codes: shorter first, then character order, so numeric codes of different lengths compare as numbers. */
    public static int compare(String a, String b) { return a.length() != b.length() ? Integer.compare(a.length(), b.length()) : a.compareTo(b); }

    /** "400000-499999,510100" to ranges (from, to). */
    public static List<String[]> parseSelection(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Name at least one account or range.");
        List<String[]> out = new ArrayList<>();
        for (String t : text.split(",")) {
            String s = t.trim();
            if (s.isEmpty()) continue;
            String[] p = s.split("-", -1);
            if (p.length > 2 || p[0].isBlank() || (p.length == 2 && p[1].isBlank())) throw new IllegalArgumentException("'" + s + "' is not an account or a range like 400000-499999.");
            String from = p[0].trim(), to = p.length == 2 ? p[1].trim() : from;
            if (compare(from, to) > 0) throw new IllegalArgumentException("The range " + s + " ends before it starts.");
            out.add(new String[] {from, to});
        }
        if (out.isEmpty()) throw new IllegalArgumentException("Name at least one account or range.");
        return out;
    }

    static boolean in(List<String[]> sel, String code) { for (String[] r : sel) if (compare(code, r[0]) >= 0 && compare(code, r[1]) <= 0) return true; return false; }

    private Map<String, Account> accounts() { Map<String, Account> m = new LinkedHashMap<>(); for (Account a : store.accounts()) m.put(a.code(), a); return m; }

    private void company(String code) { store.company(code).orElseThrow(() -> new PlatformException.Invalid("Company code " + code + " is not set up in Finance.")); }

    // ---- FI-135 ----------------------------------------------------------------------------------------------------------------------------

    public List<Map<String, Object>> definitions() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of("ref." + FiW2.REPORT_DEF).status("ACTIVE").limit(2000))) out.add(Data.mapOf("code", d.number(), "name", Data.str(d.data(), "name"), "accounts", Data.str(d.data(), "accounts"), "groupBy", Data.str(d.data(), "groupBy"), "measure", Data.str(d.data(), "measure")));
        return out;
    }

    private static long measure(String m, long debit, long credit) {
        return switch (m) { case "NET_DEBIT" -> debit - credit; case "NET_CREDIT" -> credit - debit; case "DEBIT" -> debit; case "CREDIT" -> credit; default -> throw new PlatformException.Invalid("Unknown measure " + m + "."); };
    }

    private static String dim(LineDimensions d, String by) {
        String v = d == null ? null : switch (by) { case "PROFIT_CENTRE" -> d.profitCentre(); case "SEGMENT" -> d.segment(); case "COST_CENTRE" -> d.costCentre(); case "PROJECT" -> d.project(); case "WBS" -> d.wbs(); default -> null; };
        return v == null || v.isBlank() ? "(none)" : v;
    }

    /** Runs a saved report for a company code and period: rows with the measure, a total and the number of ledger lines read. Year-end closing entries are left out. */
    public Map<String, Object> run(String company, String code, LocalDate from, LocalDate to) {
        company(company);
        Doc def = stores.of("fi").find("ref." + FiW2.REPORT_DEF, code == null ? "" : code.trim().toUpperCase()).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("There is no active saved report " + code + "."));
        List<String[]> sel = parseSelection(Data.str(def.data(), "accounts"));
        String by = Data.str(def.data(), "groupBy"), measure = Data.str(def.data(), "measure");
        Ledger book = "US_GAAP".equals(Data.str(def.data(), "ledger")) ? Ledger.US_GAAP : Ledger.IND_AS;
        Map<String, Account> acc = accounts();
        Map<String, long[]> sums = new TreeMap<>();   // key -> {debit, credit}
        long lines = 0;
        if ("ACCOUNT".equals(by)) {
            for (var e : store.balances(company, book, from, to, LedgerStore.Basis.LOCAL, false).entrySet()) if (in(sel, e.getKey())) { sums.computeIfAbsent(e.getKey(), k -> new long[2]); sums.get(e.getKey())[0] += e.getValue().debit(); sums.get(e.getKey())[1] += e.getValue().credit(); lines++; }
        } else {
            for (JournalEntry en : store.entries(company)) {
                if (en.scope() != EntryScope.ALL && !en.scope().name().equals(book.name())) continue;
                if (en.type() == EntryType.CLOSING) continue;
                if (from != null && en.date().isBefore(from)) continue;
                if (to != null && en.date().isAfter(to)) continue;
                for (JournalLine l : en.lines()) {
                    if (!in(sel, l.account())) continue;
                    String key = "MONTH".equals(by) ? en.date().toString().substring(0, 7) : dim(l.dims(), by);
                    long[] v = sums.computeIfAbsent(key, k -> new long[2]); v[0] += l.debit(); v[1] += l.credit(); lines++;
                }
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0;
        for (var e : sums.entrySet()) {
            long v = measure(measure, e.getValue()[0], e.getValue()[1]);
            total += v;
            rows.add(Data.mapOf("key", e.getKey(), "label", "ACCOUNT".equals(by) && acc.get(e.getKey()) != null ? acc.get(e.getKey()).name() : e.getKey(), "debit", e.getValue()[0], "credit", e.getValue()[1], "amount", v));
        }
        return Data.mapOf("report", def.number(), "name", Data.str(def.data(), "name"), "companyCode", company, "from", from == null ? null : from.toString(), "to", to == null ? null : to.toString(), "groupBy", by, "measure", measure, "rows", rows, "total", total, "linesRead", lines,
                "note", "Local currency, minor units. Year-end closing entries are left out. Rows by a dimension carry the value '(none)' for lines without it; dimensions are recorded only while fi.ledger.dimensions.enabled is on.");
    }

    public String csv(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder("key,label,debit,credit,amount\n");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        for (Map<String, Object> x : rows) sb.append(esc(String.valueOf(x.get("key")))).append(',').append(esc(String.valueOf(x.get("label")))).append(',').append(x.get("debit")).append(',').append(x.get("credit")).append(',').append(x.get("amount")).append('\n');
        sb.append("total,,,,").append(r.get("total")).append('\n');
        return sb.toString();
    }

    private static String esc(String s) { String t = s.length() > 0 && "=+-@".indexOf(s.charAt(0)) >= 0 ? "'" + s : s; return t.contains(",") || t.contains("\"") ? "\"" + t.replace("\"", "\"\"") + "\"" : t; }

    // ---- FI-009 ----------------------------------------------------------------------------------------------------------------------------

    /** Income statement by function: income accounts as revenue, expense accounts by the function their number falls in; expense accounts in no range are listed as unmapped and counted in the result. */
    public Map<String, Object> functionalStatement(String company, LocalDate from, LocalDate to) {
        company(company);
        List<Doc> map = stores.of("fi").list(RecordStore.Query.of("ref." + FiW2.FUNCTIONAL_AREA_MAP).status("ACTIVE").limit(5000));
        if (map.isEmpty()) throw new PlatformException.Invalid("No functional area map is loaded (FUNCTIONAL_AREA_MAP); the statement has nothing to group by.");
        Map<String, Account> acc = accounts();
        Map<String, long[]> bal = new TreeMap<>();
        for (var e : store.balances(company, Ledger.IND_AS, from, to, LedgerStore.Basis.LOCAL, false).entrySet()) bal.put(e.getKey(), new long[] {e.getValue().debit(), e.getValue().credit()});
        long revenue = 0;
        Map<String, Long> byFunction = new LinkedHashMap<>();
        Map<String, String> label = new LinkedHashMap<>();
        for (Doc m : map) label.putIfAbsent(Data.str(m.data(), "functionalArea"), Data.str(m.data(), "label"));
        List<Map<String, Object>> unmapped = new ArrayList<>();
        long unmappedTotal = 0;
        for (var e : bal.entrySet()) {
            Account a = acc.get(e.getKey());
            if (a == null || a.group()) continue;
            long net = e.getValue()[0] - e.getValue()[1];
            if (a.type() == AccountType.INCOME) { revenue += -net; continue; }
            if (a.type() != AccountType.EXPENSE) continue;
            String fn = null;
            for (Doc m : map) if (compare(e.getKey(), Data.str(m.data(), "accountFrom")) >= 0 && compare(e.getKey(), Data.str(m.data(), "accountTo")) <= 0) { fn = Data.str(m.data(), "functionalArea"); break; }
            if (fn == null) { unmapped.add(Data.mapOf("account", e.getKey(), "name", a.name(), "amount", net)); unmappedTotal += net; }
            else byFunction.merge(fn, net, Long::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long expense = unmappedTotal;
        for (var e : byFunction.entrySet()) { rows.add(Data.mapOf("function", e.getKey(), "label", label.get(e.getKey()), "amount", e.getValue())); expense += e.getValue(); }
        return Data.mapOf("companyCode", company, "from", from == null ? null : from.toString(), "to", to == null ? null : to.toString(), "revenue", revenue, "functions", rows, "unmapped", unmapped, "unmappedTotal", unmappedTotal, "expense", expense, "result", revenue - expense,
                "note", "Management presentation from the functional area map; it is not the statutory format. Local currency, minor units, IND_AS ledger, closing entries left out.");
    }

    // ---- FI-022 ----------------------------------------------------------------------------------------------------------------------------

    /** The journal number ranges of a company: per type and fiscal year the first, the last, how many numbers were used and which numbers are missing (a gap means an entry that is not in the ledger). */
    public Map<String, Object> numberRanges(String company) {
        company(company);
        Map<String, TreeSet<Long>> used = new TreeMap<>();
        for (JournalEntry e : store.entries(company)) {
            int i = e.number().lastIndexOf('/');
            if (i < 0) continue;
            try { used.computeIfAbsent(e.number().substring(0, i), k -> new TreeSet<>()).add(Long.parseLong(e.number().substring(i + 1))); } catch (NumberFormatException x) { /* not a journal number */ }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long gaps = 0;
        for (var r : used.entrySet()) {
            TreeSet<Long> n = r.getValue();
            List<Long> missing = new ArrayList<>();
            for (long x = 1; x < n.last() && missing.size() < 200; x++) if (!n.contains(x)) missing.add(x);
            gaps += missing.size();
            rows.add(Data.mapOf("range", r.getKey(), "first", n.first(), "last", n.last(), "used", (long) n.size(), "missing", missing, "gapless", missing.isEmpty()));
        }
        return Data.mapOf("companyCode", company, "rows", rows, "gaps", gaps, "note", "The numbers come from the ledger entries, which are never deleted. A gap means a number was taken and no entry was stored (it should not happen: the number is taken inside the posting transaction). Prefix, padding and external ranges are not configurable (decision A-1900).");
    }

    // ---- FI-116 ----------------------------------------------------------------------------------------------------------------------------

    /** The physical inventory of fixed assets: every active asset of the company against the counts of the named inventory. Read only. */
    public Map<String, Object> assetInventory(String company, String inventory) {
        company(company);
        if (inventory == null || inventory.isBlank()) throw new PlatformException.Invalid("Give the inventory (the name used on the counts).");
        RecordStore fi = stores.of("fi");
        Map<String, Doc> counts = new TreeMap<>();
        for (Doc c : fi.list(RecordStore.Query.of("ref." + FiW2.ASSET_COUNT).status("ACTIVE").limit(100000)))
            if (inventory.equals(Data.str(c.data(), "inventory")) && company.equals(Data.str(c.data(), "companyCode"))) counts.put(Data.str(c.data(), "asset"), c);
        List<Map<String, Object>> rows = new ArrayList<>();
        long found = 0, missing = 0, damaged = 0, notCounted = 0, elsewhere = 0;
        for (Doc a : fi.list(RecordStore.Query.of(com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET).company(company).status("ACTIVE").limit(100000))) {
            Doc c = counts.get(a.number());
            String result = c == null ? "NOT_COUNTED" : Data.str(c.data(), "result"), booked = Data.str(a.data(), "plant"), seen = c == null ? null : Data.str(c.data(), "location");
            boolean differs = c != null && "FOUND".equals(result) && seen != null && booked != null && !booked.equalsIgnoreCase(seen);
            switch (result) { case "NOT_COUNTED" -> notCounted++; case "MISSING" -> missing++; case "DAMAGED" -> damaged++; default -> found++; }
            if (differs) elsewhere++;
            rows.add(Data.mapOf("asset", a.number(), "description", Data.str(a.data(), "description"), "bookedLocation", booked, "result", result, "countedLocation", seen, "locationDiffers", differs, "bookValueBasis", a.amount()));
        }
        List<String> unknown = new ArrayList<>();
        for (String n : counts.keySet()) if (rows.stream().noneMatch(r -> n.equals(r.get("asset")))) unknown.add(n);
        return Data.mapOf("companyCode", company, "inventory", inventory, "rows", rows, "found", found, "missing", missing, "damaged", damaged, "notCounted", notCounted, "locationDiffers", elsewhere, "countsOfAssetsNotActive", unknown,
                "note", "Nothing is posted. A missing or damaged asset is dealt with by a person (retirement or impairment is a separate, approved step).");
    }

    // ---- FI-139 / FI-118 -------------------------------------------------------------------------------------------------------------------

    /** Runs every saved report of a pack for the company and period; the CSV puts the reports one after another under their code. */
    public Map<String, Object> runPack(String company, String pack, LocalDate from, LocalDate to) {
        Doc p = stores.of("fi").find("ref." + FiW2.REPORT_PACK, pack == null ? "" : pack.trim().toUpperCase()).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.NotFound("Report pack " + pack + " does not exist or is inactive."));
        List<Map<String, Object>> results = new ArrayList<>();
        StringBuilder csv = new StringBuilder();
        for (String code : Data.str(p.data(), "reports").split(",")) {
            if (code.isBlank()) continue;
            Map<String, Object> r = run(company, code.trim(), from, to);
            results.add(Data.mapOf("report", code.trim(), "total", r.get("total")));
            csv.append("# ").append(code.trim()).append('\n').append(csv(r)).append('\n');
        }
        return Data.mapOf("pack", p.number(), "name", Data.str(p.data(), "name"), "companyCode", company, "reports", results, "csv", csv.toString());
    }

    /** Group assets with their members and total cost, and the active assets at or below the low-value limit. Read only. */
    public Map<String, Object> assetGroups(String company) {
        company(company);
        long limit = config.number(FiW2.CFG_LOW_VALUE_LIMIT, company);
        RecordStore fi = stores.of("fi");
        List<Map<String, Object>> groups = new ArrayList<>();
        for (Doc g : fi.list(RecordStore.Query.of("ref." + FiW2.ASSET_GROUP).status("ACTIVE").limit(2000))) {
            if (!company.equals(Data.str(g.data(), "companyCode"))) continue;
            long cost = 0; List<String> members = new ArrayList<>(), unknown = new ArrayList<>();
            for (String n : Data.str(g.data(), "assets").split(",")) {
                if (n.isBlank()) continue;
                Doc a = fi.find(com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET, n.trim()).orElse(null);
                if (a == null || !company.equals(a.companyCode())) { unknown.add(n.trim()); continue; }
                members.add(a.number()); cost += Data.lng(a.data(), "acquisitionCost");
            }
            groups.add(Data.mapOf("group", g.number(), "name", Data.str(g.data(), "name"), "members", members, "totalCost", cost, "unknownMembers", unknown));
        }
        List<Map<String, Object>> low = new ArrayList<>();
        if (limit > 0) for (Doc a : fi.list(RecordStore.Query.of(com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET).company(company).status("ACTIVE").limit(100000)))
            if (Data.lng(a.data(), "acquisitionCost") <= limit) low.add(Data.mapOf("asset", a.number(), "description", Data.str(a.data(), "description"), "acquisitionCost", Data.lng(a.data(), "acquisitionCost")));
        return Data.mapOf("companyCode", company, "groups", groups, "lowValueLimit", limit, "lowValueAssets", low, "note", limit > 0 ? "Nothing is written off by this list." : "The low-value limit (" + FiW2.CFG_LOW_VALUE_LIMIT + ") is not set, so no low-value list is produced.");
    }

    // ---- FI-020 ----------------------------------------------------------------------------------------------------------------------------

    public record MassChange(String accounts, String indAsLine, String gaapLine, Boolean active, String namePrefix) {}

    /**
     * Mass change of the accounts in a selection: reporting lines, blocked or open, or a name prefix. Always returns the list of accounts it would change; carries it out only while fi.account.mass_change_enabled
     * is on and {@code apply} is true, one account at a time through the normal account maintenance (so a blocked-account rule or a bad line mapping stops the whole run with the account named).
     */
    public Map<String, Object> massChange(MassChange ch, boolean apply, String user) {
        List<String[]> sel;
        try { sel = parseSelection(ch.accounts()); } catch (IllegalArgumentException e) { throw new PlatformException.Invalid(e.getMessage()); }
        if (ch.indAsLine() == null && ch.gaapLine() == null && ch.active() == null) throw new PlatformException.Invalid("Give at least one change: a reporting line or the blocked flag.");
        boolean on = config.bool(FiW2.CFG_MASS_CHANGE, null);
        if (apply && !on) throw new PlatformException.Invalid(FiW2.CFG_MASS_CHANGE + " is off: only the preview is available.");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Account a : store.accounts()) {
            if (a.group() || !in(sel, a.code())) continue;
            rows.add(Data.mapOf("account", a.code(), "name", a.name(), "indAsLine", a.indAsLine(), "gaapLine", a.gaapLine(), "active", a.active()));
        }
        if (rows.isEmpty()) throw new PlatformException.Invalid("No postable account is in the selection.");
        if (apply) for (Map<String, Object> r : rows) {
            try { ledger.updateAccount(Data.str(r, "account"), new LedgerService.AccountChange(null, ch.indAsLine(), ch.gaapLine(), ch.active(), null), user); }
            catch (PlatformException e) { throw new PlatformException.Invalid(List.of("Account " + r.get("account") + ": " + String.join(" ", e.errors()), "The run stopped there; accounts before it were already changed (they are in the audit trail).")); }
        }
        return Data.mapOf("selection", ch.accounts(), "accounts", rows, "count", (long) rows.size(), "applied", apply, "enabled", on);
    }

    /** Assigns the accounts of one company code (within a selection, blank = all) to another, so the target posts to the same chart. Preview unless applied; accounts the target has are not touched. */
    public Map<String, Object> copyAssignment(String source, String target, String accounts, boolean apply, String user) {
        company(source); company(target);
        if (source.equals(target)) throw new PlatformException.Invalid("Source and target are the same company code.");
        boolean on = config.bool(FiW2.CFG_MASS_CHANGE, null);
        if (apply && !on) throw new PlatformException.Invalid(FiW2.CFG_MASS_CHANGE + " is off: only the preview is available.");
        List<String[]> sel;
        try { sel = accounts == null || accounts.isBlank() ? null : parseSelection(accounts); } catch (IllegalArgumentException e) { throw new PlatformException.Invalid(e.getMessage()); }
        Set<String> have = store.assignedAccounts(target);
        List<String> add = new ArrayList<>();
        for (String c : new TreeSet<>(store.assignedAccounts(source))) if (!have.contains(c) && (sel == null || in(sel, c))) add.add(c);
        if (apply && !add.isEmpty()) ledger.assignAccounts(target, add, user);
        return Data.mapOf("source", source, "target", target, "toAssign", add, "count", (long) add.size(), "applied", apply && !add.isEmpty(), "enabled", on);
    }
}
