package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SalesApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creating documents from other documents (quotation to order, order to delivery, delivery to billing, return to credit memo) through the DocEngine, as the caller. */
@Service
public class SdFlows implements SalesApi {
    private final DocEngine engine;
    private final Clock clock;

    public SdFlows(DocEngine engine, Clock clock) {
        this.engine = engine;
        this.clock = clock;
    }

    private String today() { return LocalDate.now(clock).toString(); }

    @Transactional
    public Doc orderFromQuotation(String quotation, String storageLocation, Principal by) {
        Doc q = engine.get("sd", SdDocTypes.QUOTATION, quotation, by);
        if (!List.of("SENT", "ACCEPTED").contains(q.status())) throw new PlatformException.Conflict("Quotation " + q.number() + " is " + q.status() + "; only a sent or accepted quotation can be converted.");
        String until = Data.str(q.data(), "validUntil");
        if (until != null && LocalDate.parse(until).isBefore(LocalDate.parse(today()))) throw new PlatformException.Conflict("Quotation " + q.number() + " expired on " + until + ".");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(q.data())) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("material", l.get("material")); o.put("qty", l.get("qty")); o.put("uom", l.get("uom")); o.put("unitPrice", l.get("unitPrice"));   // the quoted price is kept
            lines.add(o);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", q.companyCode()); h.put("customer", q.partnerId()); h.put("plant", Data.str(q.data(), "plant")); h.put("storageLocation", storageLocation); h.put("docDate", today()); h.put("currency", q.currency());
        h.put("quotation", q.number());
        if (Data.str(q.data(), "opportunity") != null) h.put("opportunity", Data.str(q.data(), "opportunity"));
        if (Data.str(q.data(), "paymentTerms") != null) h.put("paymentTerms", Data.str(q.data(), "paymentTerms"));
        Doc so = engine.create("sd", SdDocTypes.ORDER, h, lines, by);
        engine.transition("sd", SdDocTypes.QUOTATION, q.number(), "convert", Map.of("salesOrder", so.number()), by);
        engine.follow(q, "SD_ORDER", so.number(), q.companyCode(), by.username());
        return so;
    }

    /** A delivery for the open quantity of every line of the order (or of the lines named in {@code quantities}: order line number to quantity). */
    @Transactional
    public Doc deliveryFromOrder(String order, String storageLocation, Map<String, Object> quantities, Principal by) {
        Doc so = engine.get("sd", SdDocTypes.ORDER, order, by);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(so.data())) {
            long no = Data.lng(l, "lineNo"), open = Data.lng(l, "qtyMilli") - Data.lng(l, "deliveredMilli");
            Object want = quantities == null ? null : quantities.get(String.valueOf(no));
            if (quantities != null && !quantities.isEmpty() && want == null) continue;
            if (want == null && (Data.str(l, "rejectionReason") != null || Data.str(l, "lineDeliveryBlock") != null)) continue;   // SD-020: rejected and delivery-blocked lines are left out unless named
            long qty = want == null ? open : Qty.milli(want);
            if (qty <= 0) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("soLine", no); o.put("qty", Qty.of(qty));
            lines.add(o);
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("Nothing left to deliver on order " + so.number() + ".");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", so.companyCode()); h.put("salesOrder", so.number()); h.put("plant", Data.str(so.data(), "plant"));
        h.put("storageLocation", storageLocation == null || storageLocation.isBlank() ? Data.str(so.data(), "storageLocation") : storageLocation); h.put("docDate", today());
        return engine.create("sd", SdDocTypes.DELIVERY, h, lines, by);
    }

    @Transactional
    public Doc billingFromDelivery(String delivery, Object taxAmount, Principal by) {
        Doc dl = engine.get("sd", SdDocTypes.DELIVERY, delivery, by);
        List<Map<String, Object>> lines = new ArrayList<>();
        boolean first = true;
        for (Map<String, Object> l : Data.lines(dl.data())) {
            long open = Data.lng(l, "qtyMilli") - Data.lng(l, "billedMilli");
            if (open <= 0) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("dlLine", Data.lng(l, "lineNo")); o.put("qty", Qty.of(open));
            if (first && taxAmount != null && !String.valueOf(taxAmount).isBlank()) o.put("taxAmount", taxAmount);   // one tax figure for the whole document, entered on the first line
            first = false;
            lines.add(o);
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("Everything delivered on " + dl.number() + " is already billed.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", dl.companyCode()); h.put("delivery", dl.number()); h.put("docDate", today());
        return engine.create("sd", SdDocTypes.BILLING, h, lines, by);
    }

    @Transactional
    public Doc creditMemoFromReturn(String returnDoc, Object taxAmount, Principal by) {
        Doc rt = engine.get("sd", SdDocTypes.RETURN, returnDoc, by);
        if (!"RECEIVED".equals(rt.status())) throw new PlatformException.Conflict("Return " + rt.number() + " is " + rt.status() + "; credit a return after its goods are received.");
        List<Map<String, Object>> lines = new ArrayList<>();
        boolean first = true;
        for (Map<String, Object> l : Data.lines(rt.data())) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("billingLine", Data.lng(l, "billingLine")); o.put("qty", Qty.of(Data.lng(l, "qtyMilli")));
            if (first && taxAmount != null && !String.valueOf(taxAmount).isBlank()) o.put("taxAmount", taxAmount);
            first = false;
            lines.add(o);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", rt.companyCode()); h.put("returnDoc", rt.number()); h.put("docDate", today());
        return engine.create("sd", SdDocTypes.CREDIT_MEMO, h, lines, by);
    }

    // ---- SalesApi ---------------------------------------------------------------------------------------------------------------------------------------

    @Override
    @Transactional
    public String createDraft(DraftRequest r, Principal by) {
        if (!SdDocTypes.QUOTATION.equals(r.kind()) && !SdDocTypes.ORDER.equals(r.kind())) throw new PlatformException.Invalid("Kind must be QUOTATION or ORDER.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", r.companyCode()); h.put("customer", r.customer()); h.put("plant", r.plant()); h.put("docDate", today()); h.put("currency", r.currency());
        if (r.opportunity() != null) h.put("opportunity", r.opportunity());
        if (SdDocTypes.ORDER.equals(r.kind())) h.put("storageLocation", r.storageLocation());
        return engine.create("sd", r.kind(), h, r.lines(), by).number();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, List<Map<String, Object>>> customerDocuments(String customer, Principal by) {
        Map<String, List<Map<String, Object>>> out = new LinkedHashMap<>();
        for (String kind : new String[] {SdDocTypes.QUOTATION, SdDocTypes.ORDER, SdDocTypes.DELIVERY, SdDocTypes.BILLING}) {
            List<Map<String, Object>> rows = new ArrayList<>();
            if (by.has("sd." + kind.toLowerCase() + ".read")) {
                for (Doc d : engine.list("sd", kind, RecordStore.Query.of(kind).partner(customer).limit(50), by).stream().sorted(Comparator.comparing(Doc::createdAt).reversed()).limit(10).toList()) {
                    rows.add(Data.mapOf("number", d.number(), "status", d.status(), "amount", d.amount(), "currency", d.currency(), "date", String.valueOf(d.docDate())));
                }
            }
            out.put(kind.toLowerCase(), rows);
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SalesApi.Demand> openDemand(String plant, Principal by) {
        List<SalesApi.Demand> out = new ArrayList<>();
        for (String st : new String[] {"OPEN", "PARTIALLY_DELIVERED"})
            for (Doc o : engine.list("sd", SdDocTypes.ORDER, RecordStore.Query.of(SdDocTypes.ORDER).status(st).limit(5000), by)) {
                if (!plant.equals(Data.str(o.data(), "plant"))) continue;
                for (Map<String, Object> l : Data.lines(o.data())) {
                    long open = Data.lng(l, "qtyMilli") - Data.lng(l, "deliveredMilli");
                    if (open > 0) out.add(new SalesApi.Demand(o.number(), Data.str(l, "material"), open, Data.str(l, "uom"), Data.str(o.data(), "requestedDate")));
                }
            }
        return out;
    }
}
