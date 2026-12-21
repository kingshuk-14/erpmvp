package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.api.FiW3Ledgers;
import com.alphaxine.alphavyne.fi.api.NonLeadingLedgerApi;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingPreview;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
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
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Non-leading ledgers (FI-039, FI-040, FI-041). Entries are append-only records of kind NLE with their own hash chain per (company, ledger); the leading ledger, its chain and its sub-ledgers are never read for
 * writing or changed. The lines of a posting are the ones the leading ledger would get (same event, same account determination), taken from the posting simulator.
 */
@Component
public class NonLeadingLedgerService implements NonLeadingLedgerApi {
    private final RecordStores stores;
    private final PostingApi posting;
    private final ConfigApi config;
    private final LedgerStore ledger;
    private final Clock clock;

    public NonLeadingLedgerService(RecordStores stores, PostingApi posting, ConfigApi config, LedgerStore ledger, Clock clock) {
        this.stores = stores; this.posting = posting; this.config = config; this.ledger = ledger; this.clock = clock;
    }

    private RecordStore st() { return stores.of("fi"); }

    private Doc ledgerRow(String company, String code) {
        Doc l = W3.ref(stores, FiW3Ledgers.LEDGER, code);
        if (l == null || !"ACTIVE".equals(l.status()) || !"NON_LEADING".equals(Data.str(l.data(), "ledgerType"))) return null;
        String c = Data.str(l.data(), "companyCode");
        return c == null || c.isBlank() || c.equals(company) ? l : null;
    }

    private void require(String company, String code) {
        if (!config.bool(FiW3Ledgers.CFG_NONLEADING, company)) throw new PlatformException.Conflict("Non-leading ledgers are switched off (" + FiW3Ledgers.CFG_NONLEADING + ").");
        if (ledgerRow(company, code) == null) throw new PlatformException.Conflict("Ledger " + code + " is not an active non-leading ledger of company code " + company + "; nothing was posted.");
    }

    @Override public boolean isNonLeading(String companyCode, String code) { return config.bool(FiW3Ledgers.CFG_NONLEADING, companyCode) && ledgerRow(companyCode, code) != null; }

    @Override
    public List<String> ledgersOfGroup(String companyCode, String group) {
        if (!config.bool(FiW3Ledgers.CFG_NONLEADING, companyCode)) return List.of();
        Doc g = W3.ref(stores, FiW3Ledgers.LEDGER_GROUP, group);
        if (g == null || !"ACTIVE".equals(g.status())) return List.of();
        List<String> out = new ArrayList<>();
        for (String s : Data.str(g.data(), "ledgers").split(",")) if (!s.isBlank() && ledgerRow(companyCode, s.trim().toUpperCase()) != null) out.add(s.trim().toUpperCase());
        return out;
    }

    @Override
    public Result post(String code, PostingRequest request) {
        require(request.companyCode(), code);
        PostingPreview pv = posting.simulate(request);
        if (!pv.ok()) throw new PlatformException.Invalid("The posting cannot be made: " + String.join("; ", pv.errors()));
        List<Map<String, Object>> lines = new ArrayList<>();
        for (PostingPreview.Line l : pv.lines()) {
            boolean debit = l.side().toUpperCase().startsWith("D");
            lines.add(Data.mapOf("account", l.account(), "debit", debit ? l.amount() : 0L, "credit", debit ? 0L : l.amount(), "memo", l.component()));
        }
        String key = request.sourceType() + "|" + request.sourceId() + "|" + request.businessEvent();
        return append(request.companyCode(), code, request.postingDate(), request.businessEvent(), key, request.narration(), lines, request.postedBy());
    }

    /** Appends an entry; idempotent on the source key. Every line's account must exist and be postable in the company; the entry must balance. */
    Result append(String company, String code, LocalDate date, String event, String key, String narration, List<Map<String, Object>> lines, String by) {
        long dr = 0, cr = 0;
        var assigned = ledger.assignedAccounts(company);
        for (Map<String, Object> l : lines) {
            long d = Data.lng(l, "debit"), c = Data.lng(l, "credit");
            if (d < 0 || c < 0 || (d > 0) == (c > 0)) throw new PlatformException.Invalid("Each line carries either a debit or a credit amount.");
            if (!assigned.contains(Data.str(l, "account"))) throw new PlatformException.Invalid("Account " + Data.str(l, "account") + " is not postable in company code " + company + ".");
            dr += d; cr += c;
        }
        if (lines.isEmpty() || dr != cr) throw new PlatformException.Invalid("The entry does not balance (debit " + dr + ", credit " + cr + ").");
        var existing = st().list(RecordStore.Query.of(FiW3Ledgers.ENTRY).company(company).data("sourceKey", code + "|" + key).limit(1));
        if (!existing.isEmpty()) return new Result(code, existing.get(0).number(), lines.size(), dr);
        Instant now = clock.instant();
        Doc head = st().getOrCreateForUpdate(new Doc(0, FiW3Ledgers.HEAD, company + "|" + code, company, "ACTIVE", null, null, null, 0, Data.mapOf("seq", 0L, "hash", "GENESIS"), by, now, by, now, 0));
        long seq = Data.lng(head.data(), "seq") + 1;
        String prev = Data.str(head.data(), "hash");
        String number = "NL-" + code + "-" + company + "-" + String.format("%07d", seq);
        String hash = hash(prev, code, company, seq, date, event, key, lines);
        Map<String, Object> d = Data.mapOf("ledger", code, "seq", seq, "event", event, "sourceKey", code + "|" + key, "narration", narration, "lines", lines, "prevHash", prev, "hash", hash);
        st().insert(new Doc(0, FiW3Ledgers.ENTRY, number, company, "POSTED", null, date, null, dr, d, by, now, by, now, 0));
        Map<String, Object> hd = W3.copy(head.data()); hd.put("seq", seq); hd.put("hash", hash);
        W3.update(st(), W3.replaceData(head, hd, by, now));
        return new Result(code, number, lines.size(), dr);
    }

    static String hash(String prev, String code, String company, long seq, LocalDate date, String event, String key, List<Map<String, Object>> lines) {
        StringBuilder sb = new StringBuilder(prev).append('|').append(code).append('|').append(company).append('|').append(seq).append('|').append(date).append('|').append(event).append('|').append(key);
        for (Map<String, Object> l : lines) sb.append('|').append(Data.str(l, "account")).append(':').append(Data.lng(l, "debit")).append(':').append(Data.lng(l, "credit"));
        return com.alphaxine.alphavyne.fi.internal.domain.Hashing.sha256(sb.toString());
    }

    public record Row(String account, String name, long debit, long credit) {}

    private List<Doc> entries(String company, String code) {
        return st().list(RecordStore.Query.of(FiW3Ledgers.ENTRY).company(company).data("ledger", code).limit(200000));
    }

    /** Trial balance of a non-leading ledger up to a date (null = all). */
    public Map<String, Object> trialBalance(String company, String code, LocalDate asOf) {
        if (ledgerRow(company, code) == null) throw new PlatformException.Invalid("Ledger " + code + " is not a non-leading ledger of company code " + company + ".");
        Map<String, long[]> bal = new TreeMap<>();
        for (Doc e : entries(company, code)) {
            if (asOf != null && e.docDate().isAfter(asOf)) continue;
            for (Map<String, Object> l : W3.list(e.data(), "lines")) { long[] b = bal.computeIfAbsent(Data.str(l, "account"), k -> new long[2]); b[0] += Data.lng(l, "debit"); b[1] += Data.lng(l, "credit"); }
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (Account a : ledger.accounts()) names.put(a.code(), a.name());
        List<Row> rows = new ArrayList<>();
        long td = 0, tc = 0;
        for (var en : bal.entrySet()) { long net = en.getValue()[0] - en.getValue()[1]; long d = Math.max(net, 0), c = Math.max(-net, 0); rows.add(new Row(en.getKey(), names.getOrDefault(en.getKey(), ""), d, c)); td += d; tc += c; }
        return Data.mapOf("companyCode", company, "ledger", code, "asOf", asOf == null ? null : asOf.toString(), "rows", rows, "totalDebit", td, "totalCredit", tc, "balanced", td == tc);
    }

    /** Difference per account between the leading ledger (Ind AS view) and a non-leading ledger: positive = the non-leading ledger is higher on the debit side. */
    public Map<String, Object> compare(String company, String code, LocalDate asOf) {
        @SuppressWarnings("unchecked") List<Row> nl = (List<Row>) trialBalance(company, code, asOf).get("rows");
        Map<String, Long> diff = new TreeMap<>();
        for (Row r : nl) diff.merge(r.account(), r.debit() - r.credit(), Long::sum);
        var lead = ledger.balances(company, Ledger.IND_AS, null, asOf, LedgerStore.Basis.LOCAL, true);
        lead.forEach((acc, b) -> diff.merge(acc, -(b.debit() - b.credit()), Long::sum));
        List<Map<String, Object>> rows = new ArrayList<>();
        diff.forEach((acc, v) -> { if (v != 0) rows.add(Data.mapOf("account", acc, "difference", v)); });
        return Data.mapOf("companyCode", company, "ledger", code, "differences", rows, "identical", rows.isEmpty());
    }

    /** Recomputes the chain of a ledger; ok=false names the first entry that does not match. */
    public Map<String, Object> verify(String company, String code) {
        List<Doc> es = new ArrayList<>(entries(company, code));
        es.sort((a, b) -> Long.compare(Data.lng(a.data(), "seq"), Data.lng(b.data(), "seq")));
        String prev = "GENESIS"; long n = 0;
        for (Doc e : es) {
            String key = Data.str(e.data(), "sourceKey").substring(code.length() + 1);
            long seq = Data.lng(e.data(), "seq");
            String h = hash(prev, code, company, seq, e.docDate(), Data.str(e.data(), "event"), key, W3.list(e.data(), "lines"));
            if (seq != n + 1 || !prev.equals(Data.str(e.data(), "prevHash")) || !h.equals(Data.str(e.data(), "hash"))) return Data.mapOf("ok", false, "entries", n, "firstBad", e.number());
            prev = h; n++;
        }
        return Data.mapOf("ok", true, "entries", n, "firstBad", null);
    }

    /** Copies the leading ledger's entries of the period into the ledger. The accounting principle's scope picks which entries (ALL, or the Ind AS / US GAAP ones). Idempotent. */
    public Map<String, Object> mirror(String company, String code, LocalDate from, LocalDate to, Principal by) {
        require(company, code);
        Doc l = ledgerRow(company, code);
        Doc pr = W3.ref(stores, FiW3Ledgers.PRINCIPLE, Data.str(l.data(), "principle"));
        String scope = pr == null || Data.str(pr.data(), "leadingScope") == null ? "ALL" : Data.str(pr.data(), "leadingScope");
        int copied = 0, already = 0, skipped = 0;
        for (JournalEntry e : ledger.entries(company)) {
            if ((from != null && e.date().isBefore(from)) || (to != null && e.date().isAfter(to))) continue;
            if (e.scope() != EntryScope.ALL && !e.scope().name().equals(scope)) { skipped++; continue; }
            List<Map<String, Object>> lines = new ArrayList<>();
            for (JournalLine jl : e.lines()) lines.add(Data.mapOf("account", jl.account(), "debit", jl.debit(), "credit", jl.credit(), "memo", jl.memo()));
            int before = (int) st().list(RecordStore.Query.of(FiW3Ledgers.ENTRY).company(company).data("sourceKey", code + "|FI|" + e.number()).limit(1)).size();
            append(company, code, e.date(), "MIRROR", "FI|" + e.number(), e.narration(), lines, by.username());
            if (before == 1) already++; else copied++;
        }
        return Data.mapOf("companyCode", company, "ledger", code, "copied", (long) copied, "alreadyThere", (long) already, "skippedByScope", (long) skipped);
    }

    /** FI-041: posts a ledger-specific adjustment document to ONE non-leading ledger. */
    public Doc postAdjustment(Doc d, Principal by) {
        String company = d.companyCode(), code = Data.str(d.data(), "ledger");
        require(company, code);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : W3.list(d.data(), "lines")) lines.add(Data.mapOf("account", Data.str(l, "account"), "debit", Data.lng(l, "debit"), "credit", Data.lng(l, "credit"), "memo", Data.str(l, "memo")));
        Result r = append(company, code, LocalDate.parse(Data.str(d.data(), "postingDate")), "ADJUSTMENT", "LEDGERADJ|" + d.number(), Data.str(d.data(), "reason"), lines, by.username());
        Map<String, Object> data = W3.copy(d.data());
        data.put("ledgerDocument", r.documentNumber());
        return d.withData(data).withAmount(r.totalDebit());
    }

    /** The FI_ACCOUNT_CURRENCY row that applies to an account of the company (FI-016), or null. */
    public Map<String, Object> accountCurrencySetting(String company, String account) {
        for (Doc r : W3.refs(stores, com.alphaxine.alphavyne.fi.api.FiW3Currency.ACCOUNT_CURRENCY)) {
            String c = Data.str(r.data(), "companyCode");
            if (account.equals(Data.str(r.data(), "account")) && (c == null || c.isBlank() || c.equals(company))) return r.data();
        }
        return null;
    }
}
