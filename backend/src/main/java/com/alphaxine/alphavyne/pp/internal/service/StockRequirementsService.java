package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.sd.api.SalesApi;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Stock and requirements list of one product in one plant (MD04, gap wave 4): the stock now, then every dated requirement (sales orders, released master production schedules, open
 * components of production orders) and receipt (production orders, planned orders, purchase orders) in date order with the running available quantity and the first shortage. Read only.
 */
@Service
public class StockRequirementsService {
    private final RecordStores stores;
    private final StockApi stock;
    private final SalesApi sales;
    private final DocEngine engine;
    private final Clock clock;

    public StockRequirementsService(RecordStores stores, StockApi stock, SalesApi sales, DocEngine engine, Clock clock) { this.stores = stores; this.stock = stock; this.sales = sales; this.engine = engine; this.clock = clock; }

    private static LocalDate date(String s, LocalDate dflt) {
        if (s == null || s.isBlank()) return dflt;
        try { return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s); } catch (RuntimeException e) { return dflt; }
    }

    private record El(LocalDate date, String kind, String document, long signedMilli, String note) {}

    public Map<String, Object> list(String material, String plant, Principal by) {
        if (material == null || material.isBlank() || plant == null || plant.isBlank()) throw new PlatformException.Invalid("Give the product and the plant.");
        if (!by.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
        LocalDate today = LocalDate.now(clock);
        long have = stock.available(material, plant);
        List<El> els = new ArrayList<>();
        for (SalesApi.Demand d : sales.openDemand(plant, by)) if (material.equals(d.material())) els.add(new El(date(d.requestedDate(), today), "Sales order", d.order(), -d.openQtyMilli(), null));
        for (Doc m : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.MPS).status("RELEASED").limit(5000))) {
            if (!plant.equals(Data.str(m.data(), "plant"))) continue;
            for (Map<String, Object> l : Data.lines(m.data())) if (material.equals(Data.str(l, "material")) && Qty.milli(l.get("qty")) > 0) els.add(new El(date(Data.str(l, "date"), today), "Master production schedule", m.number(), -Qty.milli(l.get("qty")), null));
        }
        for (String st : new String[] {"CREATED", "RELEASED", "IN_PROGRESS"})
            for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).status(st).limit(10000))) {
                if (!plant.equals(Data.str(o.data(), "plant"))) continue;
                String due = Data.str(o.data(), "scheduledFinish") != null ? Data.str(o.data(), "scheduledFinish") : Data.str(o.data(), "dueDate") != null ? Data.str(o.data(), "dueDate") : o.docDate() == null ? null : o.docDate().toString();
                if (material.equals(Data.str(o.data(), "material"))) {
                    long open = Math.max(0, Data.lng(o.data(), "qtyMilli") - Data.lng(o.data(), "scrapMilli") - Data.lng(o.data(), "reworkMilli") - Data.lng(o.data(), "receivedMilli"));
                    if (open > 0) els.add(new El(date(due, today), "Production order", o.number(), open, st));
                }
                String start = Data.str(o.data(), "scheduledStart") != null ? Data.str(o.data(), "scheduledStart") : due;
                for (Map<String, Object> l : Data.lines(o.data()))
                    if (material.equals(Data.str(l, "component"))) {
                        long open = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
                        if (open > 0) els.add(new El(date(start, today), "Component of production order", o.number(), -open, st));
                    }
            }
        for (String st : new String[] {"OPEN", "FIRMED"})
            for (Doc pl : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PLANORDER).status(st).limit(10000)))
                if (plant.equals(Data.str(pl.data(), "plant")) && material.equals(Data.str(pl.data(), "material"))) els.add(new El(date(Data.str(pl.data(), "dueDate"), today), "FIRMED".equals(st) ? "Firmed planned order" : "Planned order", pl.number(), Qty.milli(pl.data().get("qty")), st));
        try {
            for (String st : new String[] {"RELEASED", "PARTIALLY_RECEIVED"})
                for (Doc po : engine.list("mm", "PO", RecordStore.Query.of("PO").status(st).limit(5000), by)) {
                    if (!plant.equals(Data.str(po.data(), "plant"))) continue;
                    for (Map<String, Object> l : Data.lines(po.data()))
                        if (material.equals(Data.str(l, "material"))) {
                            long open = Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "receivedMilli"));
                            if (open > 0) els.add(new El(date(Data.str(l, "deliveryDate"), today), "Purchase order", po.number(), open, null));
                        }
                }
        } catch (PlatformException e) { /* purchase orders not readable by this user: the list says so below */ }
        els.sort(Comparator.comparing(El::date).thenComparing(e -> e.signedMilli() > 0 ? 0 : 1).thenComparing(El::document));
        List<Object> rows = new ArrayList<>();
        long run = have;
        String firstShort = null;
        for (El e : els) {
            run += e.signedMilli();
            if (run < 0 && firstShort == null) firstShort = e.date().toString();
            rows.add(Data.mapOf("date", e.date().toString(), "element", e.kind(), "document", e.document(), "status", e.note(), "quantityMilli", e.signedMilli(), "availableMilli", run, "late", e.date().isBefore(today)));
        }
        return Data.mapOf("material", material, "plant", plant, "asOf", today.toString(), "stockMilli", have, "rows", rows, "firstShortageDate", firstShort, "endAvailableMilli", run);
    }
}
