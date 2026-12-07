package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.SupplyForecast;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Open purchase order quantities with their delivery dates (the order date when a line has none). */
@Component
public class PurchaseSupply implements SupplyForecast {
    private final RecordStores stores;

    public PurchaseSupply(RecordStores stores) { this.stores = stores; }

    @Override public List<Receipt> receipts(String material, String plant) {
        List<Receipt> out = new ArrayList<>();
        for (Doc po : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.PO).data("plant", plant).limit(100000))) {
            if (!po.status().equals("RELEASED") && !po.status().equals("PARTIALLY_RECEIVED")) continue;
            for (Map<String, Object> l : Data.lines(po.data())) {
                if (!material.equals(Data.str(l, "material"))) continue;
                long open = Qty.milli(l, "qty") - Data.lng(l, "receivedMilli");
                if (open <= 0) continue;
                String d = Data.str(l, "deliveryDate") != null ? Data.str(l, "deliveryDate") : po.docDate() == null ? null : po.docDate().toString();
                if (d != null) out.add(new Receipt(LocalDate.parse(d), open, po.number()));
            }
        }
        return out;
    }
}
