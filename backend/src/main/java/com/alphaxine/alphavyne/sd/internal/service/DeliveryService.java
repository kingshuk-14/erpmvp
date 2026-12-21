package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.wm.api.WarehouseApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Delivery of a sales order: picking through the warehouse (when the location is bin-managed), goods issue through inventory management and the cost-of-sales posting (GI_DELIVERY). */
@Service
public class DeliveryService {
    public static final String SOURCE = "SD_DELIVERY";
    private final RecordStores stores;
    private final SalesOrderService orders;
    private final StockApi stock;
    private final WarehouseApi warehouse;
    private final PostingApi posting;
    private final DocumentLinks links;

    public DeliveryService(RecordStores stores, SalesOrderService orders, StockApi stock, WarehouseApi warehouse, PostingApi posting, DocumentLinks links) {
        this.stores = stores;
        this.orders = orders;
        this.stock = stock;
        this.warehouse = warehouse;
        this.posting = posting;
        this.links = links;
    }

    private com.alphaxine.alphavyne.platform.config.api.ConfigApi config;

    /** SD-048: optional, so that the service still builds without a configuration (the rules stay off). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setConfig(com.alphaxine.alphavyne.platform.config.api.ConfigApi config) { this.config = config; }

    private SdW3Service w3;

    /** SD-049, SD-050: packing and batch / serial checks; optional so that the service still builds without them. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW3(SdW3Service w3) { this.w3 = w3; }

    private SdW4Service w4;

    /** SD-048, SD-018: delivery rules per customer and material and non-stock lines (wave W4); optional so that the service still builds without them. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW4(SdW4Service w4) { this.w4 = w4; }

    private boolean w4Rules(String company) { return w4 != null && w4.rulesOn(company); }

    /** Quantity that may be delivered against an open quantity of a line of an order of {@code customer}: the material's, the customer's or the company's over-delivery tolerance. */
    private long allowed(String company, String customer, String material, long open) {
        if (!w4Rules(company)) return allowed(company, open);
        return open + Math.floorDiv(open * w4.overBp(company, customer, material), 10_000L);
    }

    private boolean tracking(String company) { return config != null && w3 != null && config.bool(com.alphaxine.alphavyne.sd.api.SdW3.CFG_TRACKING, company); }

    private boolean rules(String company) { return config != null && config.bool(com.alphaxine.alphavyne.sd.api.SdW2.CFG_DELIVERY_RULES, company); }

    /** Quantity that may be delivered against an open quantity: open plus the over-delivery tolerance (basis points of the open quantity). */
    private long allowed(String company, long open) {
        if (!rules(company)) return open;
        long bp = Math.max(0, config.number(com.alphaxine.alphavyne.sd.api.SdW2.CFG_OVER_TOLERANCE_BP, company));
        return open + Math.floorDiv(open * bp, 10_000L);
    }

    /** SD-048 complete delivery: when switched on, a delivery must cover every open line of the order (less the under-delivery tolerance), so that a customer gets one shipment. */
    private void completeCheck(Doc order, Doc dl, List<String> errors) {
        boolean w4on = w4Rules(dl.companyCode());
        if (w4on) { if (!w4.completeOnly(dl.companyCode(), Data.str(order.data(), "customer"))) return; }
        else if (!rules(dl.companyCode()) || !config.bool(com.alphaxine.alphavyne.sd.api.SdW2.CFG_COMPLETE_ONLY, dl.companyCode())) return;
        long companyUnder = config == null ? 0 : Math.max(0, config.number(com.alphaxine.alphavyne.sd.api.SdW2.CFG_UNDER_TOLERANCE_BP, dl.companyCode()));
        Map<Long, Long> got = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(dl.data())) got.merge(Data.lng(l, "soLine"), Qty.milli(l, "qty"), Long::sum);
        for (Map<String, Object> ol : Data.lines(order.data())) {
            if (Data.str(ol, "rejectionReason") != null) continue;
            long open = Data.lng(ol, "qtyMilli") - Data.lng(ol, "deliveredMilli");
            if (open <= 0) continue;
            long under = w4on ? w4.underBp(dl.companyCode(), Data.str(order.data(), "customer"), Data.str(ol, "material")) : companyUnder;
            long need = open - Math.floorDiv(open * under, 10_000L);
            if (got.getOrDefault(Data.lng(ol, "lineNo"), 0L) < need) errors.add("Order line " + Data.lng(ol, "lineNo") + ": the customer takes complete deliveries only; at least " + Qty.text(need) + " must be on this delivery.");
        }
    }

    RecordStore store() { return stores.of("sd"); }

    private static Map<Long, Map<String, Object>> byNo(Doc d) {
        Map<Long, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) m.put(Data.lng(l, "lineNo"), l);
        return m;
    }

    Doc beforeSave(Doc d) {
        Doc so = store().find(SdDocTypes.ORDER, Data.str(d.data(), "salesOrder")).orElseThrow();
        List<String> errors = new ArrayList<>();
        if (!List.of("OPEN", "PARTIALLY_DELIVERED").contains(so.status())) errors.add("Sales order " + so.number() + " is " + so.status() + "; only a confirmed order with open quantity can be delivered.");
        if (Data.bool(so.data(), "creditBlocked")) errors.add("Sales order " + so.number() + " has a credit block; release it before delivering.");
        String b2Block = orders.b2Block(so, "delivery");
        if (b2Block != null) errors.add(b2Block);
        if (Data.bool(so.data(), "exportHold")) errors.add("Sales order " + so.number() + " is on export hold; a compliance reviewer must release it before delivering.");
        if (!so.companyCode().equals(d.companyCode())) errors.add("The company code must match the sales order (" + so.companyCode() + ").");
        if (!Data.str(so.data(), "plant").equals(Data.str(d.data(), "plant"))) errors.add("The plant must match the sales order (" + Data.str(so.data(), "plant") + ").");
        Map<Long, Map<String, Object>> sol = byNo(so);
        List<Map<String, Object>> out = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "soLine");
            Map<String, Object> ol = sol.get(no);
            if (ol == null) { errors.add("Sales order " + so.number() + " has no line " + no + "."); continue; }
            if (!seen.add(no) && !(tracking(d.companyCode()) && Data.str(l, "batch") != null)) errors.add("Order line " + no + " is on this delivery twice.");   // SD-050: a batch split names the order line once for each batch
            if (Data.str(ol, "rejectionReason") != null) errors.add("Order line " + no + " is rejected (" + Data.str(ol, "rejectionReason") + ") and cannot be delivered.");
            if (Data.str(ol, "lineDeliveryBlock") != null) errors.add("Order line " + no + " has a delivery block (" + Data.str(ol, "lineDeliveryBlock") + "); release it first.");
            long qty = Qty.milli(l, "qty"), open = Data.lng(ol, "qtyMilli") - Data.lng(ol, "deliveredMilli");
            if (qty <= 0) errors.add("Order line " + no + ": quantity must be greater than zero.");
            else if (qty > allowed(d.companyCode(), Data.str(so.data(), "customer"), Data.str(ol, "material"), open)) errors.add("Order line " + no + ": " + Qty.text(qty) + " exceeds the open quantity " + Qty.text(open) + ".");
            l.put("material", ol.get("material")); l.put("uom", ol.get("uom")); l.put("unitPrice", ol.get("unitPrice")); l.put("qtyMilli", qty); l.put("billedMilli", 0L); SdExactPrice.carry(ol, l);
            if (SdW4Service.nonStock(ol)) l.put("nonStock", true); else l.remove("nonStock");   // SD-018: a service or licence line moves no stock
            out.add(l);
        }
        if (tracking(d.companyCode())) {   // a batch split must still stay within the open quantity of the order line
            Map<Long, Long> sum = new LinkedHashMap<>();
            for (Map<String, Object> l : out) sum.merge(Data.lng(l, "soLine"), Qty.milli(l, "qty"), Long::sum);
            for (var e : sum.entrySet()) { Map<String, Object> ol = sol.get(e.getKey()); if (ol != null && e.getValue() > allowed(d.companyCode(), Data.str(so.data(), "customer"), Data.str(ol, "material"), Data.lng(ol, "qtyMilli") - Data.lng(ol, "deliveredMilli"))) errors.add("Order line " + e.getKey() + ": the batches add up to " + Qty.text(e.getValue()) + ", more than is open."); }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out); m.put("customer", so.partnerId());
        Doc saved = d.withData(m).withPartner(so.partnerId()).withCurrency(so.currency());
        if (tracking(d.companyCode())) { List<String> tp = w3.trackingProblems(saved); if (!tp.isEmpty()) throw new PlatformException.Invalid(tp); }
        return saved;
    }

    Doc onTransition(Doc dl, String action, Principal by) { return onTransition(dl, action, java.util.Map.of(), by); }

    Doc onTransition(Doc dl, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "reverse_gi" -> reverseGi(dl, Data.str(params, "reason"), by);
            case "pick" -> pick(dl, by);
            case "post_gi" -> postGi(dl, by);
            default -> dl;
        };
    }

    private Doc pick(Doc dl, Principal by) {
        String plant = Data.str(dl.data(), "plant"), sloc = Data.str(dl.data(), "storageLocation");
        List<Object> tasks = new ArrayList<>();
        if (warehouse.isManaged(plant, sloc)) {
            for (Map<String, Object> l : Data.lines(dl.data())) if (!Data.bool(l, "nonStock")) tasks.addAll(warehouse.pickTasks(plant, sloc, Data.str(l, "material"), Qty.milli(l, "qty"), dl.number(), by.username()));
        }
        return dl.put("pickTasks", tasks).put("pickNote", tasks.isEmpty() ? "Storage location is not bin-managed: nothing to pick, post the goods issue." : "Confirm the pick tasks in Warehouse, then post the goods issue.");
    }

    private Doc postGi(Doc dl, Principal by) {
        String so = Data.str(dl.data(), "salesOrder"), plant = Data.str(dl.data(), "plant"), sloc = Data.str(dl.data(), "storageLocation");
        Doc order = store().findForUpdate(SdDocTypes.ORDER, so).orElseThrow();
        if (!List.of("OPEN", "PARTIALLY_DELIVERED").contains(order.status())) throw new PlatformException.Conflict("Sales order " + so + " is " + order.status() + "; goods can no longer be issued against it.");
        if (Data.bool(order.data(), "creditBlocked")) throw new PlatformException.Conflict("Sales order " + so + " has a credit block.");
        if (Data.bool(order.data(), "exportHold")) throw new PlatformException.Conflict("Sales order " + so + " is on export hold.");
        Map<Long, Map<String, Object>> sol = byNo(order);
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(dl.data())) {
            Map<String, Object> ol = sol.get(Data.lng(l, "soLine"));
            long open = Data.lng(ol, "qtyMilli") - Data.lng(ol, "deliveredMilli");
            if (Qty.milli(l, "qty") > allowed(dl.companyCode(), Data.str(order.data(), "customer"), Data.str(ol, "material"), open)) errors.add("Order line " + Data.lng(l, "soLine") + ": only " + Qty.text(open) + " is still open on the order.");
        }
        completeCheck(order, dl, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (w3 != null) w3.beforePostGi(dl);
        Map<String, Long> byClass = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(dl.data())) {
            if (Data.bool(l, "nonStock")) { l.put("costValue", 0L); lines.add(l); continue; }   // SD-018: nothing leaves stock and no cost of sales is posted
            StockApi.Moved m = stock.issue(Data.str(l, "material"), plant, sloc, Qty.milli(l, "qty"), dl.number(), by.username());
            l.put("costValue", m.value()); l.put("valuationClass", m.valuationClass());
            byClass.merge(m.valuationClass(), m.value(), Long::sum);
            lines.add(l);
        }
        Map<String, Object> data = new LinkedHashMap<>(dl.data());
        List<PostingRequest.Item> items = new ArrayList<>();
        byClass.forEach((cls, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", cls), "Cost of sales " + cls)); });
        if (!items.isEmpty()) {
            PostingResult r = posting.post(new PostingRequest(BusinessEvents.GI_DELIVERY, dl.companyCode(), dl.docDate(), orders.localCurrency(dl.companyCode()),   // stock leaves at cost in the company currency, whatever currency the order is in
                 "sd", SOURCE, dl.number(), null,
                    "Goods issue " + dl.number() + " for " + so, so, Map.of(), items, List.of(new DocumentRef("SD_ORDER", so)), by.username()));
            data.put("fiDocument", r.documentId()); data.put("fiNumber", r.documentNumber());
        }
        orders.updateOrder(so, by.username(), ls -> {
            for (Map<String, Object> l : Data.lines(dl.data())) for (Map<String, Object> ol : ls) if (Data.lng(ol, "lineNo") == Data.lng(l, "soLine")) ol.put("deliveredMilli", Data.lng(ol, "deliveredMilli") + Qty.milli(l, "qty"));
            return ls;
        });
        links.link(new DocumentRef("SD_ORDER", so), new DocumentRef(SOURCE, dl.number()), DocumentLinks.Kind.FOLLOW_ON, dl.companyCode(), by.username());
        data.put("lines", lines);
        return dl.withData(data);
    }

    /** SD-047: undoes a posted goods issue that nothing was billed against. The stock returns at the cost it left at, the cost-of-sales posting is reversed and the delivered quantity of the order lines is taken back. */
    private Doc reverseGi(Doc dl, String reason, Principal by) {
        String so = Data.str(dl.data(), "salesOrder"), plant = Data.str(dl.data(), "plant"), sloc = Data.str(dl.data(), "storageLocation");
        for (Map<String, Object> l : Data.lines(dl.data()))
            if (l.get("billedMilli") != null && Data.lng(l, "billedMilli") > 0) throw new PlatformException.Conflict("Delivery " + dl.number() + " has been billed; cancel the invoice first.");
        Doc order = store().findForUpdate(SdDocTypes.ORDER, so).orElseThrow();
        if ("CANCELLED".equals(order.status()) || "CLOSED".equals(order.status())) throw new PlatformException.Conflict("Sales order " + so + " is " + order.status() + "; the goods issue cannot be reversed.");
        for (Map<String, Object> l : Data.lines(dl.data()))
            if (!Data.bool(l, "nonStock")) stock.receive(Data.str(l, "material"), plant, sloc, Qty.milli(l, "qty"), Data.lng(l, "costValue"), "GI_REVERSAL", dl.number(), by.username());
        Map<String, Object> data = new LinkedHashMap<>(dl.data());
        if (Data.str(dl.data(), "fiNumber") != null) {
            try {
                PostingResult r = posting.reverse(new com.alphaxine.alphavyne.fi.api.ReversalRequest(dl.companyCode(), Data.str(dl.data(), "fiNumber"), dl.docDate(), reason, "sd", by.username()));
                data.put("fiReversal", r.documentId());
            } catch (PlatformException.Invalid | PlatformException.Conflict e) { throw new PlatformException.Invalid("The goods issue cannot be reversed: " + e.getMessage()); }
        }
        orders.updateOrder(so, by.username(), ls -> {
            for (Map<String, Object> l : Data.lines(dl.data())) for (Map<String, Object> ol : ls) if (Data.lng(ol, "lineNo") == Data.lng(l, "soLine")) ol.put("deliveredMilli", Math.max(0, Data.lng(ol, "deliveredMilli") - Qty.milli(l, "qty")));
            return ls;
        });
        data.put("reverseReason", reason); data.put("reversedBy", by.username());
        return dl.withData(data);
    }
}
