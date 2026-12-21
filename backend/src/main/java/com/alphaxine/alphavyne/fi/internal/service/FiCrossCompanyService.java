package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Group;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Cross-company journals (FI-010). One document carries the lines of two company codes. Each company's lines must, together with one line on that company's intercompany clearing account, balance in the company's own
 * ledger: a net debit of the company's own lines is cleared by a credit to its payable to the other company, a net credit by a debit to its receivable from the other company. The two entries are posted in one
 * transaction (a refusal in either rolls back both), reference the document, and the document records both entry numbers. The two companies' own lines must also cancel each other out. Both companies must use the
 * document's currency as their local currency and the user needs access to both company codes. No account ships: the accounts are FI_IC_CLEARING rows.
 */
@Component
public class FiCrossCompanyService {
    private final RecordStores stores;
    private final LedgerService ledgerService;
    private final LedgerStore ledger;
    private final ConfigApi config;

    public FiCrossCompanyService(RecordStores stores, LedgerService ledgerService, LedgerStore ledger, ConfigApi config) { this.stores = stores; this.ledgerService = ledgerService; this.ledger = ledger; this.config = config; }

    private Doc clearing(String company, String other) {
        for (Doc r : W3.refs(stores, FiW3Group.IC_CLEARING)) if (company.equals(Data.str(r.data(), "companyA")) && other.equals(Data.str(r.data(), "companyB"))) return r;
        throw new PlatformException.Conflict("No intercompany clearing accounts for company " + company + " with " + other + " (reference data " + FiW3Group.IC_CLEARING + ").");
    }

    Doc beforeSave(Doc d) {
        String a = d.companyCode(), b = Data.str(d.data(), "partnerCompany");
        List<String> errors = new ArrayList<>();
        if (b == null || b.equals(a)) errors.add("The other company code must differ from the initiating one.");
        long dr = 0, cr = 0;
        boolean hasA = false, hasB = false;
        for (Map<String, Object> l : Data.lines(d.data())) {
            long x = Data.lng(l, "debit"), y = Data.lng(l, "credit");
            if (x < 0 || y < 0 || (x > 0) == (y > 0)) errors.add("Every line has either a debit or a credit, more than zero.");
            if ("INITIATING".equals(Data.str(l, "company"))) hasA = true; else hasB = true;
            dr += x; cr += y;
        }
        if (!hasA || !hasB) errors.add("Both companies need at least one line.");
        if (dr != cr) errors.add("The two companies' lines together must balance: debit " + dr + ", credit " + cr + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    Doc post(Doc d, Principal by) {
        String a = d.companyCode(), b = Data.str(d.data(), "partnerCompany");
        if (!config.bool(FiW3Group.CFG_CROSS, a)) throw new PlatformException.Conflict("Cross-company journals are switched off (" + FiW3Group.CFG_CROSS + ").");
        beforeSave(d);
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, a) || !by.canAccess(Principal.SCOPE_COMPANY_CODE, b)) throw new PlatformException.Forbidden("A cross-company journal needs access to both company codes.");
        Company ca = ledger.company(a).orElseThrow(() -> new PlatformException.Invalid("Company code " + a + " is not set up in Finance.")), cb = ledger.company(b).orElseThrow(() -> new PlatformException.Invalid("Company code " + b + " is not set up in Finance."));
        if (!d.currency().equals(ca.localCurrency()) || !d.currency().equals(cb.localCurrency())) throw new PlatformException.Invalid("Both companies must have " + d.currency() + " as their local currency; cross-company journals in a foreign currency are not supported.");
        LocalDate date = d.docDate();
        String refNo = d.number();
        JournalEntry ea, eb;
        try {
            ea = ledgerService.post(draft(d, a, b, "INITIATING", date, refNo), by.username());
            eb = ledgerService.post(draft(d, b, a, "OTHER", date, refNo), by.username());
        } catch (LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        return d.put("entryInitiating", ea.number()).put("entryOther", eb.number());
    }

    private Draft draft(Doc d, String company, String other, String side, LocalDate date, String ref) {
        List<Draft.DraftLine> lines = new ArrayList<>();
        long net = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            if (!side.equals(Data.str(l, "company"))) continue;
            long x = Data.lng(l, "debit"), y = Data.lng(l, "credit");
            lines.add(new Draft.DraftLine(Data.str(l, "account"), x > 0 ? x : null, y > 0 ? y : null, Data.str(l, "memo")));
            net += x - y;
        }
        if (net != 0) {
            Doc c = clearing(company, other);
            lines.add(net > 0 ? new Draft.DraftLine(Data.str(c.data(), "payableAccount"), null, net, "Payable to company " + other + " (" + ref + ")")
                    : new Draft.DraftLine(Data.str(c.data(), "receivableAccount"), -net, null, "Receivable from company " + other + " (" + ref + ")"));
        }
        return new Draft(company, date, EntryType.STANDARD, EntryScope.ALL, "Cross-company journal " + ref + ": " + Data.str(d.data(), "reason"), ref, lines, null);
    }
}
