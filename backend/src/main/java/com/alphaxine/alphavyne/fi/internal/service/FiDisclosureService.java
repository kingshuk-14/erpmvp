package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Report;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.Hashing;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Statutory reporting extracts and retention (FI-134, FI-165, FI-166, FI-147). Registers and clause-wise extracts list the ledger lines that match the accounts and partners of a FI_REGISTER row; the equity statement
 * takes opening, movement and closing of each FI_EQUITY_COMPONENT from the leading ledger; the archive manifest records, for a fiscal year that is over, the number of entries, the head of the hash chain and a digest
 * of every entry hash, so that a later export can be checked against it. Report only. Nothing is deleted: the ledger is immutable (erasure of personal data is a matter for the privacy process, not for this service).
 */
@Component
public class FiDisclosureService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final LedgerStore ledger;
    private final Clock clock;

    public FiDisclosureService(RecordStores stores, ConfigApi config, LedgerStore ledger, Clock clock) { this.stores = stores; this.config = config; this.ledger = ledger; this.clock = clock; }

    private RecordStore st() { return stores.of("fi"); }

    private void on(String key, String company, String what) { if (!config.bool(key, company)) throw new PlatformException.Conflict(what + " is switched off (" + key + ")."); }

    private static Set<String> csv(String s) {
        Set<String> out = new java.util.LinkedHashSet<>();
        if (s != null) for (String p : s.split(",")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    /** The company code of a Finance record (for the scope check of a caller). */
    public String companyOf(String kind, String number) { return st().find(kind, number).orElseThrow(() -> new PlatformException.NotFound("Finance record " + kind + " " + number + " does not exist.")).companyCode(); }

    private Company co(String company) { return ledger.company(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance.")); }

    // ---- registers and extracts (FI-165, FI-166) -------------------------------------------------------------------------------

    public Map<String, Object> register(String company, String code, LocalDate from, LocalDate to) {
        on(FiW3Report.CFG_REPORTS, company, "Disclosure reports");
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give the period: from and to, from not after to.");
        Doc r = W3.ref(stores, FiW3Report.REGISTER, code);
        if (r == null || !"ACTIVE".equals(r.status())) throw new PlatformException.Invalid("Register " + code + " does not exist or is switched off.");
        String rc = Data.str(r.data(), "companyCode");
        if (rc != null && !rc.isBlank() && !rc.equals(company)) throw new PlatformException.Invalid("Register " + code + " belongs to company code " + rc + ".");
        Set<String> accounts = csv(Data.str(r.data(), "accounts")), partners = csv(Data.str(r.data(), "partners"));
        if (accounts.isEmpty() && partners.isEmpty()) throw new PlatformException.Conflict("Register " + code + " names neither accounts nor partners; it would list the whole ledger.");
        co(company);
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> byKey = new TreeMap<>();
        long openDr = 0, openCr = 0, dr = 0, cr = 0;
        for (JournalEntry e : ledger.entries(company)) {
            if (e.date().isAfter(to)) continue;
            for (var l : e.lines()) {
                if (!accounts.isEmpty() && !accounts.contains(l.account())) continue;
                if (!partners.isEmpty() && (l.partner() == null || !partners.contains(l.partner()))) continue;
                if (e.date().isBefore(from)) { openDr += l.debit(); openCr += l.credit(); continue; }
                rows.add(Data.mapOf("entry", e.number(), "date", e.date().toString(), "account", l.account(), "partner", l.partner() == null ? "" : l.partner(), "memo", l.memo() == null ? "" : l.memo(), "debit", l.debit(), "credit", l.credit()));
                long[] t = byKey.computeIfAbsent(l.account() + "|" + (l.partner() == null ? "" : l.partner()), k -> new long[2]);
                t[0] += l.debit(); t[1] += l.credit(); dr += l.debit(); cr += l.credit();
            }
        }
        List<Map<String, Object>> totals = new ArrayList<>();
        byKey.forEach((k, v) -> { String[] p = k.split("\\|", -1); totals.add(Data.mapOf("account", p[0], "partner", p.length > 1 ? p[1] : "", "debit", v[0], "credit", v[1])); });
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("companyCode", company); o.put("register", code); o.put("title", Data.str(r.data(), "title")); o.put("clause", Data.str(r.data(), "clause") == null ? "" : Data.str(r.data(), "clause")); o.put("from", from.toString()); o.put("to", to.toString());
        o.put("openingDebit", openDr); o.put("openingCredit", openCr); o.put("rows", rows); o.put("totals", totals); o.put("totalDebit", dr); o.put("totalCredit", cr); o.put("closingDebit", openDr + dr); o.put("closingCredit", openCr + cr);
        o.put("note", "A data extract for the CA: which accounts and partners belong to the clause is the configuration's, not the product's. Nothing is filed.");
        return o;
    }

    // ---- statement of changes in equity (FI-134) -------------------------------------------------------------------------------

    public Map<String, Object> equityStatement(String company, int fiscalYear) {
        on(FiW3Report.CFG_REPORTS, company, "Disclosure reports");
        Company c = co(company);
        LocalDate from = FiscalCalendar.firstDay(fiscalYear, c.fyStartMonth()), to = FiscalCalendar.lastDay(fiscalYear, c.fyStartMonth());
        List<Doc> comps = new ArrayList<>();
        for (Doc d : W3.refs(stores, FiW3Report.EQUITY_COMPONENT)) { String rc = Data.str(d.data(), "companyCode"); if (rc == null || rc.isBlank() || rc.equals(company)) comps.add(d); }
        if (comps.isEmpty()) throw new PlatformException.Conflict("No equity components are configured (reference data " + FiW3Report.EQUITY_COMPONENT + ").");
        comps.sort(java.util.Comparator.comparingLong((Doc d) -> Data.lng(d.data(), "sort")).thenComparing(Doc::number));
        long retained = comps.stream().filter(d -> "RETAINED".equals(Data.str(d.data(), "kind"))).count();
        if (retained != 1) throw new PlatformException.Conflict("Exactly one RETAINED component is needed to take the profit of the year; there are " + retained + ".");
        Map<String, String> owner = new HashMap<>();
        for (Doc d : comps) for (String a : csv(Data.str(d.data(), "accounts"))) {
            if (AccountType.ofCode(a) != AccountType.EQUITY) throw new PlatformException.Conflict("Component " + d.number() + " names account " + a + ", which is not an equity account.");
            if (owner.put(a, d.number()) != null) throw new PlatformException.Conflict("Account " + a + " is in two components.");
        }
        Map<String, long[]> v = new TreeMap<>();   // component -> opening, movement (credit positive, excluding closing entries)
        for (Doc d : comps) v.put(d.number(), new long[2]);
        long profit = 0, otherEquity = 0;
        for (JournalEntry e : ledger.entries(company)) {
            if (e.date().isAfter(to)) continue;
            boolean before = e.date().isBefore(from), closing = e.type() == EntryType.CLOSING;
            for (var l : e.lines()) {
                long cr = l.credit() - l.debit();
                AccountType t = AccountType.ofCode(l.account());
                if (t == AccountType.EQUITY) {
                    String o = owner.get(l.account());
                    if (o == null) { if (!closing || before) otherEquity += cr; continue; }
                    if (before) v.get(o)[0] += cr; else if (!closing) v.get(o)[1] += cr;
                } else if ((t == AccountType.INCOME || t == AccountType.EXPENSE) && !before && !closing) profit += cr;
            }
        }
        // profit and loss of earlier years that were not closed into equity are part of the opening retained earnings
        long priorOpen = 0;
        for (JournalEntry e : ledger.entries(company)) if (e.date().isBefore(from) && e.type() != EntryType.CLOSING) for (var l : e.lines()) { AccountType t = AccountType.ofCode(l.account()); if (t == AccountType.INCOME || t == AccountType.EXPENSE) priorOpen += l.credit() - l.debit(); }
        List<Map<String, Object>> rows = new ArrayList<>();
        long open = 0, move = 0, close = 0;
        for (Doc d : comps) {
            boolean ret = "RETAINED".equals(Data.str(d.data(), "kind"));
            long[] x = v.get(d.number());
            long o = x[0] + (ret ? priorOpen : 0), p = ret ? profit : 0, m = x[1], cl = o + m + p;
            rows.add(Data.mapOf("component", d.number(), "name", Data.str(d.data(), "name"), "kind", Data.str(d.data(), "kind"), "opening", o, "movements", m, "profitForTheYear", p, "closing", cl));
            open += o; move += m; close += cl;
        }
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("companyCode", company); o.put("fiscalYear", (long) fiscalYear); o.put("from", from.toString()); o.put("to", to.toString()); o.put("rows", rows);
        o.put("totalOpening", open); o.put("totalMovements", move); o.put("profitForTheYear", profit); o.put("totalClosing", close); o.put("equityAccountsOutsideComponents", otherEquity);
        o.put("note", "Credit positive, from the leading ledger; closing entries are left out of the movements and the profit of the year is shown on the RETAINED component. Notes, other comprehensive income workings, EPS and segment disclosures are not built. "
                + (otherEquity != 0 ? "Equity accounts that are in no component hold " + otherEquity + ": add them to a component." : ""));
        return o;
    }

    // ---- archive manifest (FI-147) ---------------------------------------------------------------------------------------------

    private Map<String, Object> measure(String company, int fy) {
        List<JournalEntry> in = new ArrayList<>();
        for (JournalEntry e : ledger.entries(company)) if (e.fy() == fy) in.add(e);
        in.sort(java.util.Comparator.comparingLong(JournalEntry::seq));
        StringBuilder sb = new StringBuilder();
        for (JournalEntry e : in) sb.append(e.seq()).append(':').append(e.number()).append(':').append(e.hash()).append('\n');
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("entries", (long) in.size());
        m.put("firstSeq", in.isEmpty() ? 0L : in.get(0).seq()); m.put("lastSeq", in.isEmpty() ? 0L : in.get(in.size() - 1).seq());
        m.put("lastHash", in.isEmpty() ? "" : in.get(in.size() - 1).hash());
        m.put("digest", Hashing.sha256(sb.toString()));
        m.put("totalDebit", in.stream().mapToLong(JournalEntry::totalDebit).sum());
        return m;
    }

    @org.springframework.transaction.annotation.Transactional
    public Doc createManifest(String company, int fiscalYear, Principal by) {
        on(FiW3Report.CFG_ARCHIVE, company, "The archive manifest");
        Company c = co(company);
        LocalDate end = FiscalCalendar.lastDay(fiscalYear, c.fyStartMonth());
        long keep = config.number(FiW3Report.CFG_RETENTION_YEARS, company);
        LocalDate today = LocalDate.now(clock);
        if (!end.isBefore(today)) throw new PlatformException.Conflict("Fiscal year " + fiscalYear + " ends on " + end + "; its manifest can be written only after it is over.");
        if (keep > 0 && end.plusYears(keep).isAfter(today)) throw new PlatformException.Conflict("Fiscal year " + fiscalYear + " is within the " + keep + " configured years; its manifest is written after " + end.plusYears(keep) + ".");
        String number = "AM-" + company + "-" + fiscalYear;
        if (st().find(FiW3Report.MANIFEST, number).isPresent()) throw new PlatformException.Conflict("The manifest of fiscal year " + fiscalYear + " has already been written (" + number + "); a manifest is never overwritten.");
        Map<String, Object> m = measure(company, fiscalYear);
        if (Data.lng(m, "entries") == 0) throw new PlatformException.Invalid("Fiscal year " + fiscalYear + " has no entries.");
        m.put("fiscalYear", (long) fiscalYear); m.put("writtenOn", today.toString());
        var now = clock.instant();
        return st().insert(new Doc(0, FiW3Report.MANIFEST, number, company, "WRITTEN", null, end, null, Data.lng(m, "totalDebit"), m, by.username(), now, by.username(), now, 0));
    }

    public Map<String, Object> verifyManifest(String company, int fiscalYear) {
        on(FiW3Report.CFG_ARCHIVE, company, "The archive manifest");
        Doc d = st().find(FiW3Report.MANIFEST, "AM-" + company + "-" + fiscalYear).orElseThrow(() -> new PlatformException.NotFound("No manifest for company " + company + ", fiscal year " + fiscalYear + "."));
        Map<String, Object> now = measure(company, fiscalYear);
        List<String> diffs = new ArrayList<>();
        for (String k : List.of("entries", "firstSeq", "lastSeq", "lastHash", "digest", "totalDebit"))
            if (!String.valueOf(d.data().get(k)).equals(String.valueOf(now.get(k)))) diffs.add(k + ": manifest " + d.data().get(k) + ", ledger " + now.get(k));
        return Data.mapOf("manifest", d.number(), "ok", diffs.isEmpty(), "differences", diffs, "writtenOn", Data.str(d.data(), "writtenOn"));
    }
}
