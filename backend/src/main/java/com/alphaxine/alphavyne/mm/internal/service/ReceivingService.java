package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.qm.api.InspectionApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Goods receipt against a purchase order: quantity checks (with the over-delivery tolerance from configuration), stock and valuation through the StockService,
 * the accounting through the PostingApi (GR/IR clearing), order progress, document flow, and reversal.
 */
@Service
public class ReceivingService {
    public static final String SOURCE_GR = "MM_GR";
    private final RecordStores stores;
    private final PostingApi posting;
    private final DocumentLinks links;
    private final StockService stock;
    private final PurchaseRules purchases;
    private final ConfigApi config;
    private final InspectionApi inspection;
    private final QualityReceipt quality;
    private final ServiceAccrual accrual;

    public ReceivingService(RecordStores stores, PostingApi posting, DocumentLinks links, StockService stock, PurchaseRules purchases, ConfigApi config, InspectionApi inspection, QualityReceipt quality) {
        this(stores, posting, links, stock, purchases, config, inspection, quality, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ReceivingService(RecordStores stores, PostingApi posting, DocumentLinks links, StockService stock, PurchaseRules purchases, ConfigApi config, InspectionApi inspection, QualityReceipt quality, ServiceAccrual accrual) {
        this.accrual = accrual;
        this.stores = stores;
        this.posting = posting;
        this.links = links;
        this.stock = stock;
        this.purchases = purchases;
        this.config = config;
        this.inspection = inspection;
        this.quality = quality;
    }

    private MmB2Docs b2docs;

    /** Wave B2: the service entry sheet gate (MM-024). Absent in plain setups (then nothing changes). */
    @org.springframework.beans.factory.annotation.Autowired
    public void setB2Docs(MmB2Docs b2docs) { this.b2docs = b2docs; }

    RecordStore store() { return stores.of("mm"); }

    private static Map<Long, Map<String, Object>> byNo(Doc po) {
        Map<Long, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(po.data())) m.put(Data.lng(l, "lineNo"), l);
        return m;
    }

    Doc beforeSave(Doc d) {
        Doc po = store().find(MmDocTypes.PO, Data.str(d.data(), "po")).orElseThrow();
        List<String> errors = new ArrayList<>();
        if (po.data().get("subcontract") != null) errors.add("Purchase order " + po.number() + " belongs to subcontracting order " + po.data().get("subcontract") + "; receive the sub-assembly there so the components are consumed.");
        if (!po.status().equals("RELEASED") && !po.status().equals("PARTIALLY_RECEIVED")) errors.add("Purchase order " + po.number() + " is " + po.status() + "; goods can only be received against a released order.");
        if (!po.companyCode().equals(d.companyCode())) errors.add("The company code must match the purchase order (" + po.companyCode() + ").");
        if (!Data.str(po.data(), "plant").equals(Data.str(d.data(), "plant"))) errors.add("The plant must match the purchase order (" + Data.str(po.data(), "plant") + ").");
        Map<Long, Map<String, Object>> lines = byNo(po);
        List<Map<String, Object>> out = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "poLine");
            Map<String, Object> pl = lines.get(no);
            if (pl == null) { errors.add("Purchase order " + po.number() + " has no line " + no + "."); continue; }
            if (!seen.add(no)) errors.add("PO line " + no + " is received twice on this document.");
            if (Qty.milli(l, "qty") <= 0) errors.add("PO line " + no + ": quantity must be greater than zero.");
            l.put("material", pl.get("material")); l.put("uom", pl.get("uom"));
            out.add(l);
        }
        // A-766: the storage location means nothing for a service; it stays mandatory the moment any line moves stock
        if (Data.str(d.data(), "storageLocation") == null || Data.str(d.data(), "storageLocation").isBlank())
            if (out.stream().anyMatch(l -> !ServiceAccrual.isService(lines.get(Data.lng(l, "poLine"))))) errors.add("Storage location is required: this receipt contains a line that moves stock (only a receipt with service lines alone may leave it empty).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out);
        m.put("vendor", Data.str(po.data(), "vendor"));
        return d.withData(m);
    }

    Doc onTransition(Doc gr, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(gr, by);
            case "reverse" -> reverse(gr, Data.str(params, "reason"), by);
            default -> gr;
        };
    }

    private Doc post(Doc gr, Principal by) {
        String poNo = Data.str(gr.data(), "po");
        Doc po = store().findForUpdate(MmDocTypes.PO, poNo).orElseThrow();
        if (!po.status().equals("RELEASED") && !po.status().equals("PARTIALLY_RECEIVED")) throw new PlatformException.Conflict("Purchase order " + poNo + " is " + po.status() + "; goods can no longer be received against it.");
        Map<Long, Map<String, Object>> poLines = byNo(po);
        long tol = config.number(MmConfigKeys.OVER_DELIVERY, gr.companyCode());
        String plant = Data.str(gr.data(), "plant"), sloc = Data.str(gr.data(), "storageLocation");
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(gr.data())) {
            Map<String, Object> pl = poLines.get(Data.lng(l, "poLine"));
            long ordered = Data.lng(pl, "qtyMilli"), received = Data.lng(pl, "receivedMilli"), qty = Qty.milli(l, "qty");
            long allowed = ordered + ordered * tol / 10_000;
            boolean unlimited = false;
            if (config.bool(com.alphaxine.alphavyne.mm.api.MmB2.CFG_DELIVERY_COMPLETE, gr.companyCode())) {   // MM-044: tolerance of the purchasing view of the material
                Doc pv = store().find("ref." + com.alphaxine.alphavyne.mm.api.MmB2Types.MATPURCH, String.valueOf(Data.str(pl, "material"))).filter(x -> "ACTIVE".equals(x.status())).orElse(null);
                if (pv != null) {
                    unlimited = Data.bool(pv.data(), "unlimitedOverDelivery");
                    if (pv.data().get("overDeliveryBp") != null) allowed = ordered + ordered * Data.lng(pv.data(), "overDeliveryBp") / 10_000;
                }
            }
            if (b2docs != null && ServiceAccrual.isService(pl) && config.bool(com.alphaxine.alphavyne.mm.api.MmB2.CFG_SES, gr.companyCode()) && b2docs.acceptedOpen(poNo, Data.lng(l, "poLine"), received) < qty)
                errors.add("PO line " + Data.lng(l, "poLine") + ": a service is received only through an accepted service entry sheet (configuration " + com.alphaxine.alphavyne.mm.api.MmB2.CFG_SES + "); " + Qty.text(Math.max(0, b2docs.acceptedOpen(poNo, Data.lng(l, "poLine"), received))) + " is accepted and not yet received.");
            if (!unlimited && received + qty > allowed) errors.add("PO line " + Data.lng(l, "poLine") + " (" + Data.str(pl, "material") + "): ordered " + Qty.text(ordered) + ", already received " + Qty.text(received) + ", this receipt "
                    + Qty.text(qty) + " exceeds the order" + (tol > 0 ? " even with the " + tol / 100.0 + "% over-delivery tolerance" : " (over-delivery tolerance is 0; see configuration " + MmConfigKeys.OVER_DELIVERY + ")") + ".");
        }
        if ((sloc == null || sloc.isBlank()) && Data.lines(gr.data()).stream().anyMatch(l -> !ServiceAccrual.isService(poLines.get(Data.lng(l, "poLine")))))
            errors.add("Storage location is required: this receipt contains a line that moves stock (A-766).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);

        Map<String, long[]> std = new LinkedHashMap<>();   // class -> {std value, order value}
        Map<String, Long> avg = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        List<Map<String, Map<String, Object>>> services = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(gr.data())) {
            Map<String, Object> pl = poLines.get(Data.lng(l, "poLine"));
            long qty = Qty.milli(l, "qty"), orderValue = Qty.value(qty, Data.lng(pl, "unitPrice"));
            String material = Data.str(pl, "material");
            if (ServiceAccrual.isService(pl)) {   // WP-05: no stock; expense against GR/IR and an actual on the cost object, below
                if (accrual == null) throw new PlatformException.Conflict("Service lines cannot be received here (service accrual is not available).");
                l.put("lineKind", ServiceAccrual.SERVICE); l.put("orderValue", orderValue); l.put("serviceType", ServiceAccrual.unclassified(pl) ? "" : ServiceAccrual.serviceType(pl)); l.put("costObjectType", Data.str(pl, "costObjectType")); l.put("costObject", Data.str(pl, "costObject"));
                services.add(Map.of("receipt", l, "order", pl));
                lines.add(l);
                continue;
            }
            boolean inspect = quality.inspect(inspection, material, plant, Data.str(po.data(), "vendor"), gr.number());
            String into = inspect ? quality.qualitySloc() : sloc;
            StockService.Moved mv = stock.receive(material, plant, into, qty, orderValue, gr.number(), by.username(), Tracking.Track.of(l));
            l.put("stockSloc", into);
            if (inspect) {
                l.put("inQuality", true); l.put("targetSloc", sloc);
                String lot = inspection.createLot(material, plant, "GOODS_RECEIPT", gr.number(), qty, by.username(), Data.str(po.data(), "vendor")).orElseThrow();
                l.put("qmLot", lot);
                links.link(new DocumentRef(SOURCE_GR, gr.number()), new DocumentRef("QM_INSPLOT", lot), DocumentLinks.Kind.FOLLOW_ON, gr.companyCode(), by.username());
            }
            if ("STANDARD".equals(mv.control())) { long[] a = std.computeIfAbsent(mv.valuationClass(), k -> new long[2]); a[0] += mv.inventoryValue(); a[1] += orderValue; }
            else avg.merge(mv.valuationClass(), mv.inventoryValue(), Long::sum);
            l.put("inventoryValue", mv.inventoryValue()); l.put("orderValue", orderValue); l.put("control", mv.control());
            lines.add(l);
        }
        List<DocumentRef> follows = List.of(new DocumentRef("MM_PO", poNo));
        Map<String, Object> data = new LinkedHashMap<>(gr.data());
        LocalDate date = LocalDate.parse(Data.str(gr.data(), "docDate"));
        if (!avg.isEmpty()) {
            List<PostingRequest.Item> items = new ArrayList<>();
            avg.forEach((cls, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", cls), "Goods receipt " + gr.number())); });
            PostingResult r = posting.post(new PostingRequest(BusinessEvents.GR_FOR_PO, gr.companyCode(), date, gr.currency() == null ? Data.str(po.data(), "currency") : gr.currency(), "mm", SOURCE_GR, gr.number(), null,
                    "Goods receipt " + gr.number() + " for " + poNo, Data.str(gr.data(), "deliveryNote"), Map.of(), items, follows, by.username()));
            data.put("fiDocument", r.documentId()); data.put("fiNumber", r.documentNumber());
        }
        if (!std.isEmpty()) {
            List<PostingRequest.Item> items = new ArrayList<>();
            std.forEach((cls, a) -> {
                Map<String, String> dim = Map.of("materialGroup", cls);
                if (a[0] > 0) items.add(new PostingRequest.Item("STD_VALUE", a[0], dim, "Stock at standard " + cls));
                if (a[1] > 0) items.add(new PostingRequest.Item("PO_VALUE", a[1], dim, "GR/IR at order price " + cls));
                if (a[1] > a[0]) items.add(new PostingRequest.Item("VAR_DR", a[1] - a[0], dim, "Price variance " + cls));
                if (a[0] > a[1]) items.add(new PostingRequest.Item("VAR_CR", a[0] - a[1], dim, "Price variance " + cls));
            });
            PostingResult r = posting.post(new PostingRequest("GR_FOR_PO_STD", gr.companyCode(), date, Data.str(po.data(), "currency"), "mm", SOURCE_GR, gr.number() + "/STD", null,
                    "Goods receipt " + gr.number() + " for " + poNo + " (standard price)", Data.str(gr.data(), "deliveryNote"), Map.of(), items, follows, by.username()));
            data.put("fiDocumentStd", r.documentId()); data.put("fiNumberStd", r.documentNumber());
        }
        if (!services.isEmpty()) data.putAll(accrual.receive(gr, poNo, gr.currency() == null ? Data.str(po.data(), "currency") : gr.currency(), date, services, by));
        purchases.updateOrder(poNo, by.username(), pls -> {
            boolean dc = config.bool(com.alphaxine.alphavyne.mm.api.MmB2.CFG_DELIVERY_COMPLETE, gr.companyCode());
            for (Map<String, Object> l : Data.lines(gr.data())) for (Map<String, Object> pl : pls) if (Data.lng(pl, "lineNo") == Data.lng(l, "poLine")) {
                pl.put("receivedMilli", Data.lng(pl, "receivedMilli") + Qty.milli(l, "qty"));
                if (dc) {   // MM-044: the delivery-completed indicator, or an under-delivery within the tolerance, closes the line for receipt
                    long under = store().find("ref." + com.alphaxine.alphavyne.mm.api.MmB2Types.MATPURCH, String.valueOf(Data.str(pl, "material"))).filter(x -> "ACTIVE".equals(x.status())).map(x -> Data.lng(x.data(), "underDeliveryBp")).orElse(0L);
                    long ord = Data.lng(pl, "qtyMilli");
                    if (Data.bool(l, "deliveryCompleted") || (under > 0 && Data.lng(pl, "receivedMilli") >= ord - ord * under / 10_000)) pl.put("deliveryCompleted", true);
                }
            }
            return pls;
        });
        links.link(new DocumentRef("MM_PO", poNo), new DocumentRef(SOURCE_GR, gr.number()), DocumentLinks.Kind.FOLLOW_ON, gr.companyCode(), by.username());
        data.put("lines", lines);
        return gr.withData(data);
    }

    private Doc reverse(Doc gr, String reason, Principal by) {
        String poNo = Data.str(gr.data(), "po");
        Doc po = store().findForUpdate(MmDocTypes.PO, poNo).orElseThrow();
        Map<Long, Map<String, Object>> poLines = byNo(po);
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(gr.data())) {
            Map<String, Object> pl = poLines.get(Data.lng(l, "poLine"));
            long qty = Qty.milli(l, "qty");
            if (Data.lng(pl, "receivedMilli") - qty < Data.lng(pl, "invoicedMilli")) errors.add("PO line " + Data.lng(l, "poLine") + " is already invoiced for " + Qty.text(Data.lng(pl, "invoicedMilli")) + "; cancel the invoice before reversing the receipt.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (Data.lines(gr.data()).stream().anyMatch(ServiceAccrual::isService)) throw new PlatformException.Invalid("Goods receipt " + gr.number() + " contains a service receipt, which booked actual cost to a cost object and is not reversed here (approval A-765). Correct it with a credit note from the vendor and a manual cost correction.");
        String plant = Data.str(gr.data(), "plant"), sloc = Data.str(gr.data(), "storageLocation");
        List<String> open = quality.openLots(gr);
        if (!open.isEmpty()) throw new PlatformException.Invalid("Goods receipt " + gr.number() + " is still in quality inspection (lot " + String.join(", ", open) + "); take the usage decision before reversing it.");
        for (Map<String, Object> l : Data.lines(gr.data())) stock.reverseReceipt(Data.str(l, "material"), plant, Data.str(l, "stockSloc") == null ? sloc : Data.str(l, "stockSloc"), Qty.milli(l, "qty"), Data.lng(l, "inventoryValue"), gr.number(), by.username(), Tracking.Track.of(l));
        LocalDate date = LocalDate.parse(Data.str(gr.data(), "docDate"));
        Map<String, Object> data = new LinkedHashMap<>(gr.data());
        for (String k : new String[] {"fiNumber", "fiNumberStd"}) {
            if (Data.str(gr.data(), k) == null) continue;
            PostingResult r = posting.reverse(new ReversalRequest(gr.companyCode(), Data.str(gr.data(), k), date, reason, "mm", by.username()));
            data.put(k.equals("fiNumber") ? "fiReversal" : "fiReversalStd", r.documentId());
        }
        purchases.updateOrder(poNo, by.username(), pls -> {
            for (Map<String, Object> l : Data.lines(gr.data())) for (Map<String, Object> pl : pls) if (Data.lng(pl, "lineNo") == Data.lng(l, "poLine")) { pl.put("receivedMilli", Data.lng(pl, "receivedMilli") - Qty.milli(l, "qty")); pl.remove("deliveryCompleted"); }
            return pls;
        });
        data.put("reversalReason", reason);
        return gr.withData(data);
    }
}
