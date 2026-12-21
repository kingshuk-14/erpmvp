package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Posting controls of wave B1 (FI-005, FI-006, FI-014, FI-145). Each control has its own switch (default off) and reads only its own reference records; with every switch off nothing is read.
 * <ul>
 *   <li>Posting window (FI-005): {@code POSTING_PERIOD_RULE} per account type or sub-ledger type; a line of that type posts only inside [openFrom, openTo]. It applies on top of the fiscal period being
 *       open, to manual and system postings and to reversals; never to opening, migration and closing entries.</li>
 *   <li>Reconciliation accounts (FI-014): {@code RECON_ACCOUNT}; a MANUAL journal cannot post to them (the owning module posts through the posting engine).</li>
 *   <li>Field status (FI-006): {@code FIELD_STATUS} per account, MANUAL entries only (module postings carry their own text).</li>
 *   <li>Limits (FI-145): {@code POSTING_LIMIT}; the largest debit or credit total of one MANUAL entry inside an account range, for a user or for everybody, in local minor units after conversion.
 *       {@code fi.posting.limits.default_minor} &gt; 0 caps every manual entry that no limit record names. All applicable limits must hold. Fail closed: a limit with an unreadable amount blocks.</li>
 * </ul>
 */
@Service
public class PostingControlService implements PostingControlPolicy {
    private final ConfigApi config;
    private final RecordStores stores;

    public PostingControlService(ConfigApi config, RecordStores stores) { this.config = config; this.stores = stores; }

    private List<Doc> active(String kind, String company) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(5000))) if (d.companyCode() == null || d.companyCode().isBlank() || d.companyCode().equals(company)) out.add(d);
        return out;
    }

    private static boolean systemDocument(Draft d) { return d.type() == EntryType.OPENING || d.type() == EntryType.MIGRATION || d.type() == EntryType.CLOSING; }

    @Override
    public void checkDraft(Company company, Draft d, DraftValidator.Kind kind, Map<String, Account> accounts, String user, List<String> errors) {
        if (d.lines() == null || systemDocument(d) || kind == DraftValidator.Kind.CLOSING) return;
        String co = company.code();
        if (config.bool(FiB1.CFG_PERIOD_RULES, co) && d.date() != null) periodWindow(co, d, accounts, errors);
        if (config.bool(FiW1.CFG_ACCOUNT_CONTROL, co)) accountControl(co, d, errors);
        if (config.bool(com.alphaxine.alphavyne.fi.api.FiW3Currency.CFG_ACCOUNT_CURRENCY, co)) accountCurrency(company, d, errors);
        if (kind != DraftValidator.Kind.MANUAL) return;
        if (config.bool(FiB1.CFG_RECON_BLOCK, co)) reconBlock(co, d, errors);
        if (config.bool(FiB1.CFG_FIELD_STATUS, co)) fieldStatus(co, d, errors);
    }

    /** FI-016: a line in a currency that the account's FI_ACCOUNT_CURRENCY row does not allow is refused. A line without a currency is in the company currency. */
    private void accountCurrency(Company company, Draft d, List<String> errors) {
        String co = company.code();
        Map<String, Doc> rules = new LinkedHashMap<>();
        for (Doc r : active(com.alphaxine.alphavyne.fi.api.FiW3Currency.ACCOUNT_CURRENCY, co)) rules.put(Data.str(r.data(), "account"), r);
        if (rules.isEmpty()) return;
        Set<String> seen = new LinkedHashSet<>();
        for (Draft.DraftLine l : d.lines()) {
            Doc r = l == null || l.account() == null ? null : rules.get(l.account());
            if (r == null) continue;
            String cur = l.currency() == null || l.currency().isBlank() ? company.localCurrency() : l.currency();
            String allowed = "LOCAL_ONLY".equals(Data.str(r.data(), "mode")) ? company.localCurrency() : Data.str(r.data(), "currency");
            if (allowed == null || allowed.isBlank()) { if (seen.add(l.account())) errors.add("Account " + l.account() + " has a currency setting without a currency; fix FI_ACCOUNT_CURRENCY " + r.number() + "."); continue; }
            if (!allowed.equals(cur) && seen.add(l.account())) errors.add("Account " + l.account() + " takes postings only in " + allowed + ", not " + cur + ".");
        }
    }

    /** FI-019: lines to an account that is blocked for posting or marked for deletion are refused, naming the account and the reason. */
    private void accountControl(String co, Draft d, List<String> errors) {
        Map<String, Doc> blocked = new LinkedHashMap<>();
        for (Doc r : stores.of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + FiW1.ACCOUNT_CONTROL).status("ACTIVE").limit(10000))) {
            String c = Data.str(r.data(), "companyCode");
            if (c == null || c.isBlank() || c.equals(co)) blocked.put(Data.str(r.data(), "account"), r);
        }
        if (blocked.isEmpty()) return;
        Set<String> seen = new LinkedHashSet<>();
        for (Draft.DraftLine l : d.lines()) {
            Doc r = l == null || l.account() == null ? null : blocked.get(l.account());
            if (r == null || !seen.add(l.account())) continue;
            errors.add("Account " + l.account() + " is " + ("MARKED_FOR_DELETION".equals(Data.str(r.data(), "status")) ? "marked for deletion" : "blocked for posting") + ": " + Data.str(r.data(), "reason") + ".");
        }
    }

    private void periodWindow(String co, Draft d, Map<String, Account> accounts, List<String> errors) {
        Map<String, Doc> rules = new LinkedHashMap<>();
        for (Doc r : active(FiB1.POSTING_PERIOD_RULE, co)) rules.put(r.number(), r);
        if (rules.isEmpty()) return;
        Set<String> seen = new LinkedHashSet<>();
        for (Draft.DraftLine l : d.lines()) {
            if (l == null || l.account() == null) continue;
            Account a = accounts.get(l.account());
            if (a == null) continue;
            for (String token : new String[] {a.type().name(), a.reconType()}) {
                Doc r = token == null ? null : rules.get(token);
                if (r == null || !seen.add(token)) continue;
                LocalDate from, to;
                try { from = date(r, "openFrom"); to = date(r, "openTo"); }
                catch (RuntimeException e) { errors.add("The posting window of account type " + token + " has an unreadable date; posting is blocked until it is corrected."); continue; }
                if ((from != null && d.date().isBefore(from)) || (to != null && d.date().isAfter(to)))
                    errors.add("Posting date " + d.date() + " is outside the open posting window of account type " + token + " (" + (from == null ? "..." : from) + " to " + (to == null ? "..." : to) + "), account " + l.account() + ".");
            }
        }
    }

    /** Blank = no limit (null). An unreadable date throws; the caller blocks the posting (fail closed). */
    private static LocalDate date(Doc r, String f) {
        String v = Data.str(r.data(), f);
        return v == null || v.isBlank() ? null : LocalDate.parse(v);
    }

    private void reconBlock(String co, Draft d, List<String> errors) {
        Map<String, String> recon = new LinkedHashMap<>();
        for (Doc r : active(FiB1.RECON_ACCOUNT, co)) recon.put(r.number(), Data.str(r.data(), "reconType"));
        if (recon.isEmpty()) return;
        Set<String> seen = new LinkedHashSet<>();
        for (Draft.DraftLine l : d.lines()) {
            if (l == null || l.account() == null || !recon.containsKey(l.account()) || !seen.add(l.account())) continue;
            errors.add("Account " + l.account() + " is a reconciliation account (" + recon.get(l.account()) + "); a manual journal cannot post to it. Post through the " + recon.get(l.account()).toLowerCase() + " sub-ledger.");
        }
    }

    private void fieldStatus(String co, Draft d, List<String> errors) {
        Map<String, Doc> rules = new LinkedHashMap<>();
        for (Doc r : active(FiB1.FIELD_STATUS, co)) rules.put(r.number(), r);
        if (rules.isEmpty()) return;
        boolean refBlank = d.reference() == null || d.reference().isBlank();
        Set<String> refReported = new LinkedHashSet<>();
        int n = 0;
        for (Draft.DraftLine l : d.lines()) {
            n++;
            if (l == null || l.account() == null) continue;
            Doc r = rules.get(l.account());
            if (r == null) continue;
            boolean memo = l.memo() != null && !l.memo().isBlank(), partner = l.partner() != null && !l.partner().isBlank();
            String m = Data.str(r.data(), "memo"), p = Data.str(r.data(), "partner"), ref = Data.str(r.data(), "reference");
            if (FiB1.REQUIRED.equals(m) && !memo) errors.add("Line " + n + ": a memo is required on account " + l.account() + ".");
            if (FiB1.FORBIDDEN.equals(m) && memo) errors.add("Line " + n + ": a memo is not allowed on account " + l.account() + ".");
            if (FiB1.REQUIRED.equals(p) && !partner) errors.add("Line " + n + ": a business partner is required on account " + l.account() + ".");
            if (FiB1.FORBIDDEN.equals(p) && partner) errors.add("Line " + n + ": a business partner is not allowed on account " + l.account() + ".");
            if (FiB1.REQUIRED.equals(ref) && refBlank && refReported.add(l.account())) errors.add("A reference is required on an entry that posts to account " + l.account() + ".");
            if (FiB1.FORBIDDEN.equals(ref) && !refBlank && refReported.add(l.account())) errors.add("A reference is not allowed on an entry that posts to account " + l.account() + ".");
        }
    }

    @Override
    public void checkLines(Company company, Draft d, DraftValidator.Kind kind, List<JournalLine> lines, Map<String, Account> accounts, String user, List<String> errors) {
        String co = company.code();
        if (kind != DraftValidator.Kind.MANUAL || systemDocument(d) || !config.bool(FiB1.CFG_LIMITS, co)) return;
        long dflt = config.number(FiB1.CFG_LIMIT_DEFAULT, co);
        boolean named = false;
        for (Doc r : active(FiB1.POSTING_LIMIT, co)) {
            String u = Data.str(r.data(), "user");
            if (u != null && !u.isBlank() && !u.equals(user)) continue;
            named = named || (u != null && !u.isBlank());
            String from = Data.str(r.data(), "accountFrom"), to = Data.str(r.data(), "accountTo");
            long dr = 0, cr = 0;
            for (JournalLine l : lines) {
                if ((from != null && !from.isBlank() && l.account().compareTo(from) < 0) || (to != null && !to.isBlank() && l.account().compareTo(to) > 0)) continue;
                dr += l.debit(); cr += l.credit();
            }
            Object raw = r.data().get("maxAmount");
            if (raw == null) { errors.add("Posting limit " + r.number() + " has no amount; posting is blocked until it is corrected."); continue; }
            long max = Data.lng(r.data(), "maxAmount");
            if (Math.max(dr, cr) > max) errors.add("Posting limit " + r.number() + (u != null && !u.isBlank() ? " for " + u : "") + ": the entry posts " + Math.max(dr, cr) + " (minor units) on the account range, more than the limit of " + max + ".");
        }
        if (dflt > 0 && !named) {
            long dr = lines.stream().mapToLong(JournalLine::debit).sum();
            if (dr > dflt) errors.add("The entry totals " + dr + " (minor units), more than the default manual posting limit of " + dflt + ".");
        }
    }

    /** The controls in force for one company, for the read-only overview (the same records the checks read). */
    public Map<String, Object> overview(String company) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("periodRulesEnabled", config.bool(FiB1.CFG_PERIOD_RULES, company));
        out.put("reconBlockEnabled", config.bool(FiB1.CFG_RECON_BLOCK, company));
        out.put("limitsEnabled", config.bool(FiB1.CFG_LIMITS, company));
        out.put("fieldStatusEnabled", config.bool(FiB1.CFG_FIELD_STATUS, company));
        out.put("defaultLimitMinor", config.number(FiB1.CFG_LIMIT_DEFAULT, company));
        for (String k : new String[] {FiB1.POSTING_PERIOD_RULE, FiB1.RECON_ACCOUNT, FiB1.POSTING_LIMIT, FiB1.FIELD_STATUS}) {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Doc d : active(k, company)) { Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("code", d.number()); rows.add(m); }
            out.put(k, rows);
        }
        return out;
    }
}
