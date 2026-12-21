package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Bank;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Customer virtual accounts and receipts from a bank statement (FI-090). A credit line whose reference or description contains the number of exactly one active virtual account belongs to that account's customer.
 * Proposing changes nothing. Creating makes one DRAFT customer receipt per matched line (once: a VAMATCH record keeps statement and line) and never posts or applies it; a person or the existing fi.ar.auto_apply
 * policy does that. A line that fits two virtual accounts, or none, is listed as unmatched and left for a person.
 */
@Component
public class FiVirtualAccountService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final Clock clock;

    public FiVirtualAccountService(RecordStores stores, ConfigApi config, OrgDirectory org, Clock clock) { this.stores = stores; this.config = config; this.org = org; this.clock = clock; }

    private RecordStore st() { return stores.of("fi"); }

    public String companyOfStatement(String number) { return st().find(FiDocTypes.BANKSTMT, number).orElseThrow(() -> new PlatformException.NotFound("Bank statement " + number + " does not exist.")).companyCode(); }

    public Map<String, Object> propose(String statement) {
        Doc s = st().find(FiDocTypes.BANKSTMT, statement).orElseThrow(() -> new PlatformException.NotFound("Bank statement " + statement + " does not exist."));
        String company = s.companyCode();
        if (!config.bool(FiW3Bank.CFG_VIRTUAL, company)) throw new PlatformException.Conflict("Virtual accounts are switched off (" + FiW3Bank.CFG_VIRTUAL + ").");
        if ("DRAFT".equals(s.status()) || "CANCELLED".equals(s.status())) throw new PlatformException.Conflict("Statement " + statement + " is " + s.status() + "; import it first.");
        List<Doc> vas = new ArrayList<>();
        for (Doc v : W3.refs(stores, FiW3Bank.VIRTUAL_ACCOUNT)) {
            if (!company.equals(Data.str(v.data(), "companyCode"))) continue;
            String ba = Data.str(v.data(), "bankAccount");
            if (ba == null || ba.isBlank() || ba.equals(Data.str(s.data(), "bankAccount"))) vas.add(v);
        }
        List<Map<String, Object>> matched = new ArrayList<>(), unmatched = new ArrayList<>();
        for (Map<String, Object> l : W3.list(s.data(), "stmtLines")) {
            long amount = Data.lng(l, "amount");
            if (amount <= 0) continue;
            String hay = (Data.str(l, "reference") == null ? "" : Data.str(l, "reference")) + " " + (Data.str(l, "description") == null ? "" : Data.str(l, "description"));
            List<Doc> hits = vas.stream().filter(v -> hay.contains(v.number())).toList();
            Map<String, Object> row = Data.mapOf("line", Data.lng(l, "n"), "date", Data.str(l, "date"), "reference", Data.str(l, "reference"), "amount", amount);
            if (hits.size() == 1) {
                row.put("virtualAccount", hits.get(0).number()); row.put("customer", Data.str(hits.get(0).data(), "customer"));
                row.put("receipt", st().find(FiW3Bank.VA_MATCH, statement + "#" + Data.lng(l, "n")).map(m -> Data.str(m.data(), "receipt")).orElse(null));
                matched.add(row);
            } else { row.put("reason", hits.isEmpty() ? "no virtual account in the reference or description" : "more than one virtual account fits"); unmatched.add(row); }
        }
        return Data.mapOf("statement", statement, "companyCode", company, "matched", matched, "unmatched", unmatched, "note", "Proposal only. Receipts are created as drafts; posting and applying stay with a person or fi.ar.auto_apply.");
    }

    @org.springframework.transaction.annotation.Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> createReceipts(String statement, DocEngine engine, Principal by) {
        Map<String, Object> p = propose(statement);
        String company = Data.str(p, "companyCode");
        Doc s = st().find(FiDocTypes.BANKSTMT, statement).orElseThrow();
        String cur = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " has no currency."));
        List<String> created = new ArrayList<>();
        for (Map<String, Object> m : (List<Map<String, Object>>) p.get("matched")) {
            if (m.get("receipt") != null) continue;
            String key = statement + "#" + Data.lng(m, "line");
            Doc r = engine.create("fi", FiDocTypes.CUSTRECEIPT, Data.mapOf("companyCode", company, "customer", Data.str(m, "customer"), "postingDate", Data.str(m, "date"), "currency", cur, "amount", Data.lng(m, "amount"),
                    "bankReference", "VA " + Data.str(m, "virtualAccount") + " / " + Data.str(m, "reference")), null, by);
            var now = clock.instant();
            st().insert(new Doc(0, FiW3Bank.VA_MATCH, key, company, "LINKED", null, s.docDate(), cur, Data.lng(m, "amount"), Data.mapOf("receipt", r.number(), "virtualAccount", Data.str(m, "virtualAccount"), "customer", Data.str(m, "customer")), by.username(), now, by.username(), now, 0));
            created.add(r.number());
        }
        return Data.mapOf("statement", statement, "created", created, "unmatched", p.get("unmatched"));
    }
}
