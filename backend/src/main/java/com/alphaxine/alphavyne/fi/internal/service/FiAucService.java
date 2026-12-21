package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.AucApi;
import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-110 assets under construction. A cost line item is posted to the AuC (event ASSET_AUC_CAPEX); line items are settled to an existing or a new fixed asset (event ASSET_AUC_SETTLEMENT), each line settled once.
 * An AuC is not depreciated; the asset it is settled to is, from the settlement. Settlement from Controlling (a capex internal order) reaches this service only through {@link AucApi}, which fails closed
 * unless fi.asset.capex_settlement_enabled is on (approval A-200 is open). Off by default (fi.asset.auc.enabled).
 */
@Service
public class FiAucService implements AucApi {
    private final RecordStores stores;
    private final PostingApi posting;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final NumberingApi numbering;
    private final DocumentLinks links;
    private final Clock clock;

    public FiAucService(RecordStores stores, PostingApi posting, ConfigApi config, OrgDirectory org, NumberingApi numbering, DocumentLinks links, Clock clock) {
        this.stores = stores; this.posting = posting; this.config = config; this.org = org; this.numbering = numbering; this.links = links; this.clock = clock;
    }

    private RecordStore st() { return stores.of("fi"); }

    private void require(String company) {
        if (!config.bool(FiW3Assets.CFG_AUC, company)) throw new PlatformException.Conflict("Assets under construction are switched off (" + FiW3Assets.CFG_AUC + ").");
    }

    Doc beforeSave(Doc d) {
        String local = org.companyCurrency(d.companyCode()).orElse(null);
        if (local != null && !local.equals(d.currency())) throw new PlatformException.Invalid("An asset under construction is kept in the company currency (" + local + ").");
        return d;
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        require(d.companyCode());
        return switch (action) {
            case "open" -> d;
            case "add_cost" -> addCost(d, params, by.username(), "FI_AUC");
            case "settle" -> settle(d, params, by);
            case "close" -> close(d);
            default -> throw new PlatformException.Invalid("Unknown action " + action);
        };
    }

    private Doc close(Doc d) {
        for (Map<String, Object> l : W3.list(d.data(), "lineItems")) if (!Data.bool(l, "settled") && !Data.bool(l, "reversed")) throw new PlatformException.Invalid("Line item " + Data.lng(l, "no") + " is not settled to an asset.");
        return d;
    }

    private Doc addCost(Doc d, Map<String, Object> p, String actor, String sourceType) {
        LocalDate date = LocalDate.parse(Data.str(p, "date"));
        long amount = Data.lng(p, "amount");
        if (amount <= 0) throw new PlatformException.Invalid("The amount must be positive.");
        List<Map<String, Object>> items = W3.list(d.data(), "lineItems");
        int no = items.size() + 1;
        String cls = Data.str(d.data(), "targetClass");
        PostingResult r = posting.post(new PostingRequest(FiW3Assets.EV_AUC_CAPEX, d.companyCode(), date, d.currency(), "fi", sourceType, d.number() + "/" + no, null,
                "Capex " + d.number() + ": " + Data.str(p, "description"), Data.str(p, "source"), cls == null ? Map.of() : Map.of("materialGroup", cls), List.of(new PostingRequest.Item("AMOUNT", amount)),
                List.of(new DocumentRef("FI_AUC", d.number())), actor));
        Map<String, Object> line = Data.mapOf("no", (long) no, "date", date.toString(), "amount", amount, "description", Data.str(p, "description"), "source", Data.str(p, "source"),
                "itemType", Data.str(p, "itemType") == null ? "OTHER" : Data.str(p, "itemType"), "financeDocument", r.documentNumber(), "settled", false);
        items.add(line);
        Map<String, Object> data = W3.copy(d.data());
        data.put("lineItems", items);
        data.put("totalCost", Data.lng(d.data(), "totalCost") + amount);
        return d.withData(data);
    }

    private Doc settle(Doc d, Map<String, Object> p, Principal by) {
        List<Map<String, Object>> items = W3.list(d.data(), "lineItems");
        String sel = Data.str(p, "items") == null ? "ALL" : Data.str(p, "items").trim();
        java.util.Set<Long> chosen = new java.util.LinkedHashSet<>();
        if ("ALL".equalsIgnoreCase(sel)) { for (Map<String, Object> l : items) if (!Data.bool(l, "settled") && !Data.bool(l, "reversed")) chosen.add(Data.lng(l, "no")); }
        else for (String s : sel.split(",")) { try { chosen.add(Long.parseLong(s.trim())); } catch (NumberFormatException e) { throw new PlatformException.Invalid("Line item numbers are whole numbers separated by commas, or ALL."); } }
        if (chosen.isEmpty()) throw new PlatformException.Invalid("There is nothing to settle.");
        long sum = 0;
        for (long n : chosen) {
            Map<String, Object> l = items.stream().filter(x -> Data.lng(x, "no") == n).findFirst().orElseThrow(() -> new PlatformException.Invalid("Line item " + n + " does not exist."));
            if (Data.bool(l, "reversed")) throw new PlatformException.Invalid("Line item " + n + " was reversed.");
            if (Data.bool(l, "settled")) throw new PlatformException.Invalid("Line item " + n + " is already settled to " + Data.str(l, "settledTo") + ".");
            sum += Data.lng(l, "amount");
        }
        LocalDate date = LocalDate.parse(Data.str(p, "date"));
        String target = Data.str(p, "target").trim().toUpperCase(java.util.Locale.ROOT).equals("NEW") ? "NEW" : Data.str(p, "target").trim();
        Instant now = clock.instant();
        String targetNo;
        String cls;
        if ("NEW".equals(target)) {
            cls = Data.str(p, "assetClass") != null ? Data.str(p, "assetClass") : Data.str(d.data(), "targetClass");
            if (cls == null) throw new PlatformException.Invalid("Name the asset class of the new asset (or set the class on the AuC).");
            Doc c = W3.ref(stores, "ASSET_CLASS", cls);
            if (c == null || !"ACTIVE".equals(c.status())) throw new PlatformException.Invalid("Asset class " + cls + " does not exist or is switched off.");
            String method = Data.str(c.data(), "defaultMethod");
            if (method == null) throw new PlatformException.Invalid("Asset class " + cls + " has no default method: create the asset first and settle to it.");
            targetNo = numbering.next("FI_" + FiDocTypes.ASSET, "*", 0);
        } else {
            Doc a = st().find(FiDocTypes.ASSET, target).orElseThrow(() -> new PlatformException.Invalid("Asset " + target + " does not exist."));
            if (!a.companyCode().equals(d.companyCode())) throw new PlatformException.Invalid("Asset " + target + " belongs to company code " + a.companyCode() + ".");
            if (!"ACTIVE".equals(a.status())) throw new PlatformException.Invalid("Asset " + target + " is " + a.status() + "; only an active asset takes a settlement.");
            cls = Data.str(a.data(), "assetClass");
            targetNo = a.number();
        }
        PostingResult r = posting.post(new PostingRequest(FiW3Assets.EV_AUC_SETTLEMENT, d.companyCode(), date, d.currency(), "fi", "FI_AUC_SETTLE", d.number() + "/" + chosen, null,
                "Settlement of " + d.number() + " to " + targetNo, null, Map.of("materialGroup", cls), List.of(new PostingRequest.Item("AMOUNT", sum)), List.of(new DocumentRef("FI_AUC", d.number())), by.username()));
        if ("NEW".equals(target)) {
            Doc c = W3.ref(stores, "ASSET_CLASS", cls);
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("companyCode", d.companyCode()); a.put("assetClass", cls); a.put("description", Data.str(p, "description") != null ? Data.str(p, "description") : Data.str(d.data(), "description"));
            a.put("acquisitionDate", date.toString()); a.put("currency", d.currency()); a.put("acquisitionCost", sum);
            a.put("residualValue", com.alphaxine.alphavyne.fi.internal.domain.AreaDepreciation.share(sum, Data.lng(c.data(), "residualBp")));
            for (String[] m : new String[][] {{"method", "defaultMethod"}, {"lifeMonths", "defaultLifeMonths"}, {"rateBp", "defaultRateBp"}}) if (c.data().get(m[1]) != null) a.put(m[0], c.data().get(m[1]));
            a.put("accumDep", 0L); a.put("accumDep2", 0L); a.put("monthsDepreciated", 0L); a.put("revalAdj", 0L); a.put("capitalisedDoc", r.documentId()); a.put("aucSource", d.number());
            st().insert(new Doc(0, FiDocTypes.ASSET, targetNo, d.companyCode(), "ACTIVE", null, date, d.currency(), sum, a, by.username(), now, by.username(), now, 0));
        } else {
            Doc a = st().find(FiDocTypes.ASSET, targetNo).orElseThrow();
            Map<String, Object> data = W3.copy(a.data());
            data.put("acquisitionCost", Data.lng(a.data(), "acquisitionCost") + sum);
            List<Map<String, Object>> add = W3.list(a.data(), "aucSettlements");
            add.add(Data.mapOf("auc", d.number(), "date", date.toString(), "amount", sum));
            data.put("aucSettlements", add);
            W3.update(st(), W3.replace(a, a.status(), data, by.username(), now).withAmount(Data.lng(data, "acquisitionCost")));
        }
        for (Map<String, Object> l : items) if (chosen.contains(Data.lng(l, "no"))) { l.put("settled", true); l.put("settledTo", targetNo); l.put("settlementDocument", r.documentNumber()); l.put("settledOn", date.toString()); }
        links.link(new DocumentRef("FI_AUC", d.number()), new DocumentRef(BusinessEvents.FI_DOCUMENT, r.documentId()), DocumentLinks.Kind.FOLLOW_ON, d.companyCode(), by.username());
        Map<String, Object> data = W3.copy(d.data());
        data.put("lineItems", items);
        data.put("settledTotal", Data.lng(d.data(), "settledTotal") + sum);
        return d.withData(data);
    }

    // ---- AucApi (other modules; fails closed) ------------------------------------------------------------------------------

    @Override
    public CostResult addCost(CostRequest q) {
        require(q.companyCode());
        if (!config.bool(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, q.companyCode())) throw new PlatformException.Conflict("Settlement of capex to an asset under construction from another module is switched off (" + FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT + "; approval A-200).");
        Doc d = st().findForUpdate(FiW3Assets.AUC, q.auc()).orElseThrow(() -> new PlatformException.Invalid("Asset under construction " + q.auc() + " does not exist."));
        if (!d.companyCode().equals(q.companyCode())) throw new PlatformException.Invalid("The AuC belongs to company code " + d.companyCode() + ".");
        if (!"OPEN".equals(d.status())) throw new PlatformException.Conflict("Asset under construction " + q.auc() + " is " + d.status() + ", not OPEN.");
        String key = q.sourceModule() + ":" + q.sourceDocument();
        for (Map<String, Object> l : W3.list(d.data(), "lineItems")) if (key.equals(Data.str(l, "source")) && !Data.bool(l, "reversed")) return new CostResult(q.auc(), (int) Data.lng(l, "no"), Data.str(l, "financeDocument"));   // idempotent
        Map<String, Object> p = Data.mapOf("date", q.date().toString(), "amount", q.amount(), "description", q.description(), "source", q.sourceModule() + ":" + q.sourceDocument(), "itemType", q.itemType());
        Doc n = addCost(d, p, q.actor() == null ? "system" : q.actor(), "FI_AUC_API");
        W3.update(st(), W3.replaceData(d, n.data(), q.actor() == null ? "system" : q.actor(), clock.instant()).withAmount(Data.lng(n.data(), "totalCost")));
        List<Map<String, Object>> items = W3.list(n.data(), "lineItems");
        Map<String, Object> last = items.get(items.size() - 1);
        return new CostResult(q.auc(), (int) Data.lng(last, "no"), Data.str(last, "financeDocument"));
    }

    @Override
    public void reverseCost(String companyCode, String auc, String sourceModule, String sourceDocument, LocalDate date, String reason, String actor) {
        Doc d = st().findForUpdate(FiW3Assets.AUC, auc).orElseThrow(() -> new PlatformException.Invalid("Asset under construction " + auc + " does not exist."));
        if (!d.companyCode().equals(companyCode)) throw new PlatformException.Invalid("The AuC belongs to company code " + d.companyCode() + ".");
        String key = sourceModule + ":" + sourceDocument;
        List<Map<String, Object>> items = W3.list(d.data(), "lineItems");
        Map<String, Object> line = null;
        for (Map<String, Object> l : items) if (key.equals(Data.str(l, "source"))) line = l;
        if (line == null) throw new PlatformException.Invalid("Asset under construction " + auc + " has no cost line for " + key + ".");
        if (Data.bool(line, "reversed")) return;   // already reversed: nothing to do
        if (!"OPEN".equals(d.status())) throw new PlatformException.Conflict("Asset under construction " + auc + " is " + d.status() + ", not OPEN.");
        if (Data.bool(line, "settled")) throw new PlatformException.Conflict("Cost line " + Data.lng(line, "no") + " of " + auc + " is already settled to " + Data.str(line, "settledTo") + "; reverse that settlement first.");
        String by = actor == null ? "system" : actor;
        posting.reverse(new ReversalRequest(companyCode, Data.str(line, "financeDocument"), date, "Reversal of AuC cost " + key + (reason == null ? "" : ": " + reason), "fi", by));
        line.put("reversed", true); line.put("reversedOn", date.toString());
        Map<String, Object> data = W3.copy(d.data());
        data.put("lineItems", items);
        data.put("totalCost", Data.lng(d.data(), "totalCost") - Data.lng(line, "amount"));
        W3.update(st(), W3.replaceData(d, data, by, clock.instant()).withAmount(Data.lng(data, "totalCost")));
    }

    // ---- report ----------------------------------------------------------------------------------------------------------------

    public Map<String, Object> report(String company) {
        List<Map<String, Object>> rows = new ArrayList<>();
        long open = 0, total = 0;
        for (Doc d : st().list(RecordStore.Query.of(FiW3Assets.AUC).company(company).limit(5000))) {
            if ("DRAFT".equals(d.status()) || "CANCELLED".equals(d.status())) continue;
            long cost = Data.lng(d.data(), "totalCost"), settled = Data.lng(d.data(), "settledTotal");
            rows.add(Data.mapOf("auc", d.number(), "description", Data.str(d.data(), "description"), "status", d.status(), "capexOrder", Data.str(d.data(), "capexOrder"), "cost", cost, "settled", settled, "balance", cost - settled,
                    "lineItems", (long) W3.list(d.data(), "lineItems").size(), "unsettledItems", W3.list(d.data(), "lineItems").stream().filter(l -> !Data.bool(l, "settled") && !Data.bool(l, "reversed")).count()));
            total += cost; open += cost - settled;
        }
        return Data.mapOf("companyCode", company, "rows", rows, "totalCost", total, "openBalance", open, "note", "The open balance is the AuC account balance: it is not depreciated until settled to an asset.");
    }
}
