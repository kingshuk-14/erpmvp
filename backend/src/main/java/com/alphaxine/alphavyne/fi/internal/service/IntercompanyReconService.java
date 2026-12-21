package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-052 intercompany reconciliation at document level. For one pair of company codes, the open receivables of company A on the partner that stands for company B are matched one to one with the open payables of B
 * on the partner that stands for A: same currency, same amount, the older item first when several fit. What is left on either side is listed with its document, date and amount and with the explanation recorded
 * for it (reference kind IC_RESOLUTION: OPEN, EXPLAINED, DISPUTED, AGREED_TO_CORRECT). The elimination run (IntercompanyService) compares balances per pair and currency; this report says which documents make the
 * difference. Read only: nothing is posted and nothing is cleared.
 */
@Service
public class IntercompanyReconService {
    private final RecordStores stores;
    private final SubledgerService subledger;

    public IntercompanyReconService(RecordStores stores, SubledgerService subledger) { this.stores = stores; this.subledger = subledger; }

    private Map<String, String> partners() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Doc r : stores.of("fi").list(RecordStore.Query.of("ref." + FiExt.IC_PARTNER).status("ACTIVE").limit(5000))) m.put(r.number(), Data.str(r.data(), "companyCode"));
        return m;
    }

    private List<OpenItem> items(String company, String type, String counterpart, LocalDate asOf, Map<String, String> partners) {
        List<OpenItem> out = new ArrayList<>();
        for (OpenItem i : subledger.openItems(company, type, null, true)) if (counterpart.equals(partners.get(i.partnerId())) && !i.itemDate().isAfter(asOf) && i.residualTxn() != 0) out.add(i);
        out.sort(Comparator.comparing(OpenItem::itemDate).thenComparingLong(OpenItem::id));
        return out;
    }

    private Map<String, Doc> resolutions() {
        Map<String, Doc> m = new LinkedHashMap<>();
        for (Doc r : stores.of("fi").list(RecordStore.Query.of("ref." + FiW1.IC_RESOLUTION).status("ACTIVE").limit(10000))) m.put(Data.str(r.data(), "companyCode") + "|" + Data.str(r.data(), "document"), r);
        return m;
    }

    private Map<String, Object> row(String side, OpenItem i, Map<String, Doc> res) {
        Doc r = res.get(i.companyCode() + "|" + i.entryNumber());
        return Data.mapOf("side", side, "company", i.companyCode(), "document", i.entryNumber(), "date", i.itemDate().toString(), "currency", i.currency(), "amount", i.residualTxn(), "amountLocal", i.residualLocal(),
                "resolution", r == null ? "NONE" : Data.str(r.data(), "status"), "note", r == null ? null : Data.str(r.data(), "note"));
    }

    public Map<String, Object> reconcile(String companyA, String companyB, LocalDate asOf) {
        if (companyA == null || companyB == null || companyA.equals(companyB)) throw new PlatformException.Invalid("Give two different company codes.");
        Map<String, String> partners = partners();
        if (partners.isEmpty()) return Data.mapOf("companyA", companyA, "companyB", companyB, "asOf", asOf.toString(), "noPartners", true, "matched", List.of(), "unmatched", List.of(), "note", "No intercompany partners are configured (Admin Console, Reference data, Intercompany partners), so there is nothing to reconcile.");
        List<OpenItem> recv = items(companyA, "AR", companyB, asOf, partners), pay = new ArrayList<>(items(companyB, "AP", companyA, asOf, partners));
        Map<String, Doc> res = resolutions();
        List<Map<String, Object>> matched = new ArrayList<>(), unmatched = new ArrayList<>();
        long matchedAmount = 0;
        for (OpenItem r : recv) {
            OpenItem hit = null;
            for (OpenItem p : pay) if (p.currency().equals(r.currency()) && Math.abs(p.residualTxn()) == Math.abs(r.residualTxn())) { hit = p; break; }
            if (hit == null) { unmatched.add(row("RECEIVABLE", r, res)); continue; }
            pay.remove(hit);
            matched.add(Data.mapOf("receivable", r.entryNumber(), "payable", hit.entryNumber(), "currency", r.currency(), "amount", r.residualTxn(), "receivableDate", r.itemDate().toString(), "payableDate", hit.itemDate().toString()));
            matchedAmount += Math.abs(r.residualTxn());
        }
        for (OpenItem p : pay) unmatched.add(row("PAYABLE", p, res));
        long open = unmatched.stream().filter(x -> "NONE".equals(x.get("resolution")) || "OPEN".equals(x.get("resolution"))).count();
        return Data.mapOf("companyA", companyA, "companyB", companyB, "asOf", asOf.toString(), "matched", matched, "matchedCount", (long) matched.size(), "unmatched", unmatched, "unmatchedCount", (long) unmatched.size(),
                "withoutExplanation", open, "reconciled", unmatched.isEmpty(),
                "note", "Items are matched by currency and amount, oldest first. A difference is shown, never adjusted; record an explanation as an intercompany resolution. Nothing was posted.");
    }
}
