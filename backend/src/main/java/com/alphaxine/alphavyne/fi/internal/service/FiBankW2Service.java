package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Gap wave 2 bank statements: FI-093 structured statement files (MT940, CAMT.053) read into the bank-neutral lines, FI-094 the posting of open statement lines that a bank posting rule names (bank charges,
 * interest) as a journal. Both sit behind flags (default off); with them off the statement behaves as before. A rule names an explicit counter account - nothing is derived from the line text beyond the
 * phrase match - and the posting is a manual journal by the person who runs the action, so the usual posting checks (open period, account active, balanced) apply.
 */
@Service
public class FiBankW2Service {
    private final LedgerStore store;
    private final LedgerService ledger;
    private final RecordStores stores;
    private final ConfigApi config;

    public FiBankW2Service(LedgerStore store, LedgerService ledger, RecordStores stores, ConfigApi config) { this.store = store; this.ledger = ledger; this.stores = stores; this.config = config; }

    // ---- FI-093 ------------------------------------------------------------------------------------------------------------------------

    /** Before the import: with the flag on, a structured file in the statement text becomes the bank-neutral CSV; its balances must equal the document's. Otherwise the document is returned unchanged. */
    public Doc prepareImport(Doc d) {
        String text = Data.str(d.data(), "statementText");
        if (text == null || !BankStatementParser.looksStructured(text) || !config.bool(FiW2.CFG_STRUCTURED_IMPORT, "*")) return d;
        BankStatementParser.Statement s = BankStatementParser.parse(text);
        if (s.currency() != null && !s.currency().equals(d.currency())) throw new PlatformException.Invalid("The " + s.format() + " file is in " + s.currency() + " but the statement document is in " + d.currency() + ".");
        long opening = Data.lng(d.data(), "openingBalance"), closing = Data.lng(d.data(), "closingBalance");
        if (s.opening() != null && s.opening() != opening) throw new PlatformException.Invalid("The opening balance in the " + s.format() + " file is " + s.opening() + " but the document says " + opening + " (minor units).");
        if (s.closing() != null && s.closing() != closing) throw new PlatformException.Invalid("The closing balance in the " + s.format() + " file is " + s.closing() + " but the document says " + closing + " (minor units).");
        return d.put("statementText", s.csv()).put("sourceFormat", s.format()).put("sourceAccount", s.account() == null ? "" : s.account());
    }

    // ---- FI-094 ------------------------------------------------------------------------------------------------------------------------

    /** The rule validator: the counter account must be a postable, active, non-reconciliation G/L account. */
    public List<String> checkRule(Map<String, Object> data) {
        List<String> e = new ArrayList<>();
        String phrase = Data.str(data, "phrase");
        if (phrase == null || phrase.isBlank()) e.add("The phrase may not be blank.");
        String acc = Data.str(data, "counterAccount");
        Account a = store.accounts().stream().filter(x -> x.code().equals(acc)).findFirst().orElse(null);
        if (a == null) e.add("Account " + acc + " does not exist.");
        else {
            if (a.group()) e.add("Account " + acc + " is a group account and cannot be posted to.");
            if (!a.active()) e.add("Account " + acc + " is blocked.");
            if (a.reconType() != null) e.add("Account " + acc + " is a reconciliation account (customers or vendors); post those through their documents.");
        }
        return e;
    }

    private record Rule(String code, String phrase, boolean out, String account, String costCentre, String text) {}

    private List<Rule> rules(String company) {
        List<Rule> out = new ArrayList<>();
        for (Doc r : stores.of("fi").list(RecordStore.Query.of("ref." + FiW2.BANK_POSTING_RULE).status("ACTIVE").limit(2000))) {
            String cc = Data.str(r.data(), "companyCode");
            if (cc != null && !cc.isBlank() && !cc.equals(company)) continue;
            out.add(new Rule(r.number(), Data.str(r.data(), "phrase").toLowerCase(Locale.ROOT), "OUT".equals(Data.str(r.data(), "direction")), Data.str(r.data(), "counterAccount"), Data.str(r.data(), "costCentre"), Data.str(r.data(), "text")));
        }
        out.sort((x, y) -> x.code().compareTo(y.code()));   // the first rule by code that fits wins; deterministic
        return out;
    }

    @SuppressWarnings("unchecked")
    public Doc postByRules(Doc d, Principal by) {
        if (!config.bool(FiW2.CFG_POSTING_RULES, "*")) throw new PlatformException.Invalid("Posting from a statement is off: switch fi.bank.posting_rules_enabled on, and keep at least one active bank posting rule.");
        List<Rule> rules = rules(d.companyCode());
        if (rules.isEmpty()) throw new PlatformException.Invalid("There is no active bank posting rule for company " + d.companyCode() + " (Finance, Bank posting rules).");
        String bank = Data.str(d.data(), "bankAccount");
        List<Map<String, Object>> ls = new ArrayList<>();
        if (d.data().get("stmtLines") instanceof List<?> l) for (Object x : l) ls.add(new LinkedHashMap<>((Map<String, Object>) x));
        int posted = 0;
        List<String> numbers = new ArrayList<>();
        for (Map<String, Object> l : ls) {
            if (!"OPEN".equals(l.get("status"))) continue;
            long amount = Data.lng(l, "amount");
            String desc = (Data.str(l, "description") + " " + Data.str(l, "reference")).toLowerCase(Locale.ROOT);
            Rule rule = null;
            for (Rule r : rules) if (r.out() == (amount < 0) && desc.contains(r.phrase())) { rule = r; break; }
            if (rule == null) continue;
            if (rule.account().equals(bank)) throw new PlatformException.Invalid("Rule " + rule.code() + " names the bank account itself as the counter account.");
            long abs = Math.abs(amount);
            String memo = rule.text() != null && !rule.text().isBlank() ? rule.text() : "Bank statement " + d.number() + " line " + l.get("n") + ": " + Data.str(l, "description");
            LineDimensions dims = rule.costCentre() == null || rule.costCentre().isBlank() ? null : LineDimensions.of(rule.costCentre(), null, null, null, null);
            Draft.DraftLine bankLine = amount > 0 ? new Draft.DraftLine(bank, abs, 0L, memo) : new Draft.DraftLine(bank, 0L, abs, memo);
            Draft.DraftLine counter = amount > 0 ? new Draft.DraftLine(rule.account(), 0L, abs, memo).withDims(dims) : new Draft.DraftLine(rule.account(), abs, 0L, memo).withDims(dims);
            JournalEntry e = ledger.post(new Draft(d.companyCode(), LocalDate.parse(Data.str(l, "date")), EntryType.STANDARD, EntryScope.ALL, memo, d.number() + "#" + l.get("n"), List.of(bankLine, counter), null), by.username());
            l.put("status", "MATCHED"); l.put("item", "GL:" + e.number() + "#1"); l.put("rule", "POSTING_RULE"); l.put("postingRule", rule.code()); l.put("matchedBy", by.username()); l.remove("hint");
            numbers.add(e.number());
            posted++;
        }
        if (posted == 0) throw new PlatformException.Conflict("No open statement line fits a bank posting rule (the text of the line, its direction); nothing was posted.");
        return d.put("stmtLines", ls).put("lastPostedJournals", String.join(", ", numbers));
    }
}
