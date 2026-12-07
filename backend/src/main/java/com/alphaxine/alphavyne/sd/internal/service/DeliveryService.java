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
            if (!seen.add(no)) errors.add("Order line " + no + " is on this delivery twice.");
            long qty = Qty.milli(l, "qty"), open = Data.lng(ol, "qtyMilli") - Data.lng(ol, "deliveredMilli");
            if (qty <= 0) errors.add("Order line " + no + ": quantity must be greater than zero.");
            else if (qty > open) errors.add("Order line " + no + ": " + Qty.text(qty) + " exceeds the open quantity " + Qty.text(open) + ".");
            l.put("material", ol.get("material")); l.put("uom", ol.get("uom")); l.put("unitPrice", ol.get("unitPrice")); l.put("qtyMilli", qty); l.put("billedMilli", 0L);
            out.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out); m.put("customer", so.partnerId());
        return d.withData(m).withPartner(so.partnerId()).withCurrency(so.currency());
    }

    Doc onTransition(Doc dl, String action, Principal by) {
        return switch (action) {
            case "pick" -> pick(dl, by);
            case "post_gi" -> postGi(dl, by);
            default -> dl;
        };
    }

    private Doc pick(Doc dl, Principal by) {
        String plant = Data.str(dl.data(), "plant"), sloc = Data.str(dl.data(), "storageLocation");
        List<Object> tasks = new ArrayList<>();
        if (warehouse.isManaged(plant, sloc)) {
            for (Map<String, Object> l : Data.lines(dl.data())) tasks.addAll(warehouse.pickTasks(plant, sloc, Data.str(l, "material"), Qty.milli(l, "qty"), dl.number(), by.username()));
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
            if (Qty.milli(l, "qty") > open) errors.add("Order line " + Data.lng(l, "soLine") + ": only " + Qty.text(open) + " is still open on the order.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Long> byClass = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(dl.data())) {
            StockApi.Moved m = stock.issue(Data.str(l, "material"), plant, sloc, Qty.milli(l, "qty"), dl.number(), by.username());
            l.put("costValue", m.value()); l.put("valuationClass", m.valuationClass());
            byClass.merge(m.valuationClass(), m.value(), Long::sum);
            lines.add(l);
        }
        Map<String, Object> data = new LinkedHashMap<>(dl.data());
        List<PostingRequest.Item> items = new ArrayList<>();
        byClass.forEach((cls, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", cls), "Cost of sales " + cls)); });
        if (!items.isEmpty()) {
            PostingResult r = posting.post(new PostingRequest(BusinessEvents.GI_DELIVERY, dl.companyCode(), dl.docDate(), dl.currency(), "sd", SOURCE, dl.number(), null,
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
}
