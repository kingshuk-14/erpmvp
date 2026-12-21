package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import com.alphaxine.alphavyne.sd.api.ServiceBillingApi;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Billing of services without a delivery (A-1301, SD gap "order-related billing without delivery"). The invoice (SVCINV) is a draft until a Sales user posts it with SALES_BILLING.
 * What a line bills is named by a source key; the key is a row of kind BILLSRC whose number is the key, unique in the database, claimed in the same transaction as the draft (HELD), marked
 * BILLED when the invoice posts and RELEASED when the draft is discarded or the posted invoice cancelled. A RELEASED key can be claimed again, nothing else can. Tax is entered, never calculated here.
 */
@Service
public class ServiceBillingService implements ServiceBillingApi {
    private final RecordStores stores;
    private final PostingApi posting;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final Clock clock;

    public ServiceBillingService(RecordStores stores, PostingApi posting, NumberingApi numbering, ConfigApi config, Clock clock) { this.stores = stores; this.posting = posting; this.numbering = numbering; this.config = config; this.clock = clock; }

    private RecordStore store() { return stores.of("sd"); }

    private void requireOn(String company) {
        if (!config.bool(SdRevenue.CFG_SERVICE_BILLING, company)) throw new PlatformException.Conflict("Service billing is switched off (configuration " + SdRevenue.CFG_SERVICE_BILLING + ").");
    }

    /** Totals and checks shared by the engine and the API. */
    static Map<String, Object> totals(Map<String, Object> data, List<Map<String, Object>> lines, List<String> errors) {
        long net = 0, tax = 0; int n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            long amount;
            if (l.get("amount") != null) amount = Data.lng(l, "amount");
            else if (l.get("unitPrice") != null && l.get("qty") != null) { amount = Qty.value(Qty.milli(l, "qty"), Data.lng(l, "unitPrice")); l.put("amount", amount); }
            else { errors.add("Line " + n + ": give an amount, or a quantity and a unit price."); continue; }
            if (amount <= 0) errors.add("Line " + n + ": the amount must be greater than zero.");
            net += amount; tax += l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
        }
        Map<String, Object> m = new LinkedHashMap<>(data); m.put("net", net); m.put("tax", tax); m.put("gross", net + tax);
        return m;
    }

    // ---- API ---------------------------------------------------------------------------------------------------------------

    @Override
    public String createDraft(Draft d, Principal by) {
        requireOn(d.companyCode());
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, d.companyCode())) throw new PlatformException.Forbidden("You have no access to company code " + d.companyCode() + ".");
        List<String> errors = new ArrayList<>();
        if (d.customer() == null || d.customer().isBlank()) errors.add("The draft has no customer.");
        if (d.lines() == null || d.lines().isEmpty()) errors.add("The draft has no line.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        List<Map<String, Object>> lines = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Line l : d.lines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("description", l.description()); if (l.qtyMilli() > 0) m.put("qty", Qty.of(l.qtyMilli())); if (l.unitPrice() > 0) m.put("unitPrice", l.unitPrice());
            m.put("amount", l.net()); if (l.tax() > 0) m.put("taxAmount", l.tax());
            if (l.wbs() != null && !l.wbs().isBlank()) m.put("wbs", l.wbs());
            if (l.sourceKey() != null && !l.sourceKey().isBlank()) { if (!seen.add(l.sourceKey())) errors.add("Source " + l.sourceKey() + " is on two lines of the same draft."); m.put("sourceKey", l.sourceKey()); }
            lines.add(m);
        }
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("companyCode", d.companyCode()); header.put("customer", d.customer()); header.put("docDate", d.date().toString()); header.put("currency", d.currency());
        if (d.project() != null) header.put("project", d.project()); if (d.revenueContract() != null) header.put("revenueContract", d.revenueContract());
        header.put("source", d.source() == null ? "MANUAL" : d.source()); if (d.runRef() != null) header.put("runRef", d.runRef()); if (d.reference() != null) header.put("reference", d.reference());
        if (d.periodFrom() != null) header.put("periodFrom", d.periodFrom().toString()); if (d.periodTo() != null) header.put("periodTo", d.periodTo().toString());
        Map<String, Object> data = totals(header, lines, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        data.put("lines", lines);
        String number = numbering.next("SD_" + SdRevenue.SVCINV, "*", 0);
        Instant at = Instant.now(clock);
        Doc doc = new Doc(0, SdRevenue.SVCINV, number, d.companyCode(), "DRAFT", d.customer(), d.date(), d.currency(), Data.lng(data, "gross"), data, by.username(), at, by.username(), at, 0);
        for (String key : seen) claim(key, number, d.companyCode(), by, at);
        store().insert(doc);
        return number;
    }

    /** Claims a source key for a draft: a new row, or a RELEASED one taken over; anything else is a double billing and is refused. */
    private void claim(String key, String invoice, String company, Principal by, Instant at) {
        Optional<Doc> old = store().findForUpdate(SdRevenue.BILLSRC, key);
        Map<String, Object> data = Data.mapOf("invoice", invoice);
        if (old.isPresent()) {
            if (!SdRevenue.RELEASED.equals(old.get().status())) throw new PlatformException.Conflict("Source " + key + " is already billed or held by invoice " + Data.str(old.get().data(), "invoice") + ".");
            store().update(new Doc(old.get().id(), SdRevenue.BILLSRC, key, company, SdRevenue.HELD, null, null, null, 0, data, old.get().createdBy(), old.get().createdAt(), by.username(), at, old.get().version()));
        } else store().insert(new Doc(0, SdRevenue.BILLSRC, key, company, SdRevenue.HELD, null, null, null, 0, data, by.username(), at, by.username(), at, 0));
    }

    private void setMarkers(Doc inv, String status, Principal by) {
        for (Map<String, Object> l : Data.lines(inv.data())) {
            String key = Data.str(l, "sourceKey");
            if (key == null) continue;
            Doc m = store().findForUpdate(SdRevenue.BILLSRC, key).orElseThrow(() -> new PlatformException.Invalid("The claim of source " + key + " is missing."));
            if (!inv.number().equals(Data.str(m.data(), "invoice"))) throw new PlatformException.Conflict("Source " + key + " belongs to invoice " + Data.str(m.data(), "invoice") + ".");
            store().update(m.withStatus(status).withData(Data.mapOf("invoice", SdRevenue.RELEASED.equals(status) ? "" : inv.number())));
        }
    }

    // ---- document hooks ------------------------------------------------------------------------------------------------

    Doc beforeSave(Doc d, Principal by, boolean creating) {
        requireOn(d.companyCode());
        List<Map<String, Object>> lines = Data.lines(d.data());
        List<String> errors = new ArrayList<>();
        Optional<Doc> old = creating || d.number() == null ? Optional.empty() : store().find(SdRevenue.SVCINV, d.number());
        Set<String> oldKeys = new LinkedHashSet<>(), newKeys = new LinkedHashSet<>();
        Map<String, Map<String, Object>> oldByKey = new LinkedHashMap<>();
        old.ifPresent(o -> Data.lines(o.data()).forEach(l -> { if (Data.str(l, "sourceKey") != null) oldByKey.put(Data.str(l, "sourceKey"), l); }));
        oldKeys.addAll(oldByKey.keySet());
        for (Map<String, Object> l : lines) {
            String k = Data.str(l, "sourceKey");
            if (k == null) continue;
            newKeys.add(k);
            Map<String, Object> o = oldByKey.get(k);
            if (o == null) errors.add("The source key " + k + " cannot be typed in: lines that bill a timesheet or a plan are created by a billing run.");
            else for (String f : new String[] {"amount", "qty", "unitPrice", "taxAmount", "description"}) if (!String.valueOf(o.get(f)).equals(String.valueOf(l.get(f)))) errors.add("The line for source " + k + " is locked (" + f + "); discard the draft and run the billing again to change it.");
        }
        if (!newKeys.equals(oldKeys)) errors.add("Lines that bill a source cannot be added or removed; discard the draft to release the sources.");
        String order = Data.str(d.data(), "salesOrder");
        if (order != null) checkOrder(d, order, lines, errors);
        Map<String, Object> data = totals(d.data(), lines, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        data.put("lines", lines);
        return d.withData(data).withAmount(Data.lng(data, "gross"));
    }

    private void checkOrder(Doc d, String order, List<Map<String, Object>> lines, List<String> errors) {
        Doc so = store().find(SdDocTypes.ORDER, order).orElse(null);
        if (so == null) { errors.add("Sales order " + order + " does not exist."); return; }
        if (!List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED").contains(so.status())) errors.add("Sales order " + order + " is " + so.status() + "; only a confirmed order can be billed.");
        if (!String.valueOf(Data.str(so.data(), "customer")).equals(Data.str(d.data(), "customer"))) errors.add("Sales order " + order + " belongs to another customer.");
        Map<Long, Long> billed = new java.util.HashMap<>();
        for (Doc other : store().list(RecordStore.Query.of(SdRevenue.SVCINV).data("salesOrder", order).limit(100_000)))
            if (!"CANCELLED".equals(other.status()) && !other.number().equals(d.number())) for (Map<String, Object> l : Data.lines(other.data())) if (l.get("soLine") != null) billed.merge(Data.lng(l, "soLine"), Qty.milli(l, "qty"), Long::sum);
        Map<Long, Long> now = new java.util.HashMap<>();
        for (Map<String, Object> l : lines) {
            if (l.get("soLine") == null) { errors.add("Order-related billing: every line names the order line it bills."); continue; }
            now.merge(Data.lng(l, "soLine"), Qty.milli(l, "qty"), Long::sum);
        }
        for (var e : now.entrySet()) {
            Map<String, Object> ol = Data.lines(so.data()).stream().filter(x -> Data.lng(x, "lineNo") == e.getKey()).findFirst().orElse(null);
            if (ol == null) { errors.add("Sales order " + order + " has no line " + e.getKey() + "."); continue; }
            if (e.getValue() + billed.getOrDefault(e.getKey(), 0L) > Qty.milli(ol, "qty")) errors.add("Order line " + e.getKey() + ": more than the ordered quantity would be billed.");
        }
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "post" -> {
                requireOn(d.companyCode());
                long net = Data.lng(d.data(), "net"), tax = Data.lng(d.data(), "tax");
                if (net <= 0) throw new PlatformException.Invalid("The invoice has no amount.");
                List<PostingRequest.Item> items = new ArrayList<>(List.of(new PostingRequest.Item("GROSS", net + tax), new PostingRequest.Item("NET", net)));
                if (tax > 0) items.add(new PostingRequest.Item("TAX", tax));
                String project = Data.str(d.data(), "project");
                Set<String> wbs = new LinkedHashSet<>();
                for (Map<String, Object> l : Data.lines(d.data())) wbs.add(String.valueOf(Data.str(l, "wbs")));
                String oneWbs = project != null && wbs.size() == 1 && !wbs.contains("null") ? LineDimensions.qualifiedWbs(project, wbs.iterator().next()) : null;
                PostingResult r = posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, d.companyCode(), d.docDate(), d.currency(), "sd", SdRevenue.SOURCE_SVC, d.number(), d.partnerId(), "Service invoice " + d.number(), d.number(), Map.of(), items, List.of(), by.username())
                        .withLedgerDimensions(LineDimensions.of(null, null, null, project, oneWbs)));
                setMarkers(d, SdRevenue.BILLED, by);
                return d.put("fiDocument", r.documentId()).put("fiNumber", r.documentNumber());
            }
            case "discard" -> { setMarkers(d, SdRevenue.RELEASED, by); return d; }
            case "cancel" -> {
                PostingResult r = posting.reverse(new ReversalRequest(d.companyCode(), Data.str(d.data(), "fiNumber"), d.docDate(), Data.str(params, "reason"), "sd", by.username()));
                setMarkers(d, SdRevenue.RELEASED, by);
                return d.put("fiReversal", r.documentId());
            }
            default -> { return d; }
        }
    }

    @Override
    public Set<String> claimedKeys(String prefix) {
        Set<String> out = new LinkedHashSet<>();
        for (Doc m : store().list(RecordStore.Query.of(SdRevenue.BILLSRC).limit(1_000_000))) if (!SdRevenue.RELEASED.equals(m.status()) && (prefix == null || m.number().startsWith(prefix))) out.add(m.number());
        return out;
    }
}
