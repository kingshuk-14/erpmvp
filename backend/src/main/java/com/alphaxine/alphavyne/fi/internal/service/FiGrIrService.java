package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.api.GrIrBalanceProvider;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * FI-045 clearing of old GR/IR balances. The balance lines come from Materials Management through {@link GrIrBalanceProvider} (read only; no provider or a failing provider refuses, never "nothing open").
 * The proposal lists lines in the company currency whose oldest receipt is at least fi.grir.min_age_days old and that were not cleared before. Posting (fi.grir.clearing_enabled, both accounts set) debits the
 * GR/IR account and credits the offset account with the total in one journal and records each line (FI_GRIR_CLEARING) so it is never cleared twice. The purchase order itself is not changed.
 */
@Service
public class FiGrIrService {
    private final List<GrIrBalanceProvider> providers;
    private final RecordStores stores;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final LedgerService ledger;

    @Autowired
    public FiGrIrService(List<GrIrBalanceProvider> providers, RecordStores stores, ConfigApi config, OrgDirectory org, LedgerService ledger) { this.providers = providers; this.stores = stores; this.config = config; this.org = org; this.ledger = ledger; }

    public Map<String, Object> proposal(String company, LocalDate asOf) {
        if (asOf == null) throw new PlatformException.Invalid("Give the as-of date.");
        long minAge = config.number(FiW2.CFG_GRIR_MIN_AGE, company);
        if (minAge <= 0) throw new PlatformException.Invalid("The age of a GR/IR balance to clear (" + FiW2.CFG_GRIR_MIN_AGE + ") is not set; the proposal is refused until the owner sets it.");
        if (providers.isEmpty()) throw new PlatformException.Conflict("Materials Management does not provide GR/IR balances here; nothing can be proposed.");
        String local = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
        Set<String> cleared = new HashSet<>();
        for (Doc c : stores.of("fi").list(RecordStore.Query.of("ref." + FiW2.GRIR_CLEARING).status("ACTIVE").limit(200000))) cleared.add(Data.str(c.data(), "po") + "|" + Data.lng(c.data(), "poLine"));
        List<Map<String, Object>> rows = new ArrayList<>(), skipped = new ArrayList<>();
        long total = 0;
        for (GrIrBalanceProvider p : providers) for (GrIrBalanceProvider.Item i : p.balances(company, asOf)) {
            if (i.balance() <= 0 || i.ageDays() < minAge || cleared.contains(i.po() + "|" + i.poLine())) continue;
            if (!local.equals(i.currency())) { skipped.add(Data.mapOf("po", i.po(), "poLine", i.poLine(), "currency", i.currency(), "balance", i.balance(), "reason", "foreign currency: not cleared here")); continue; }
            rows.add(Data.mapOf("po", i.po(), "poLine", i.poLine(), "vendor", i.vendor(), "balance", i.balance(), "oldestReceipt", i.oldestReceipt().toString(), "ageDays", i.ageDays()));
            total += i.balance();
        }
        return Data.mapOf("companyCode", company, "asOf", asOf.toString(), "minAgeDays", minAge, "rows", rows, "total", total, "notCleared", skipped, "note", "A balance is cleared by a journal that debits the GR/IR account and credits the offset account; the order is not changed. Review each line first: a late invoice for it would post against a cleared balance.");
    }

    @SuppressWarnings("unchecked")
    public String post(String company, LocalDate asOf, String user) {
        if (!config.bool(FiW2.CFG_GRIR_ENABLED, company)) throw new PlatformException.Conflict("Clearing GR/IR balances is switched off (fi.grir.clearing_enabled).");
        String gr = config.string(FiW2.CFG_GRIR_ACCOUNT, company), off = config.string(FiW2.CFG_GRIR_OFFSET, company);
        if (gr == null || gr.isBlank() || off == null || off.isBlank()) throw new PlatformException.Invalid("Set the GR/IR account and the offset account (" + FiW2.CFG_GRIR_ACCOUNT + ", " + FiW2.CFG_GRIR_OFFSET + ") first.");
        Map<String, Object> pr = proposal(company, asOf);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) pr.get("rows");
        long total = ((Number) pr.get("total")).longValue();
        if (rows.isEmpty() || total <= 0) throw new PlatformException.Conflict("No GR/IR balance is old enough to clear.");
        String text = "Clearing of old GR/IR balances as of " + asOf + " (" + rows.size() + " lines)";
        String number = ledger.post(new Draft(company, asOf, EntryType.STANDARD, EntryScope.ALL, text, "GRIR " + asOf,
                List.of(new Draft.DraftLine(gr, total, 0L, text), new Draft.DraftLine(off, 0L, total, text)), null), user).number();
        Instant at = Instant.now();
        int n = 0;
        for (Map<String, Object> r : rows) {
            n++;
            stores.of("fi").insert(new Doc(0, "ref." + FiW2.GRIR_CLEARING, number + "#" + n, company, "ACTIVE", null, asOf, org.companyCurrency(company).orElse("INR"), 0,
                    Data.mapOf("po", r.get("po"), "poLine", r.get("poLine"), "amount", r.get("balance"), "journal", number, "asOf", asOf.toString()), user, at, user, at, 0));
        }
        return number;
    }
}
