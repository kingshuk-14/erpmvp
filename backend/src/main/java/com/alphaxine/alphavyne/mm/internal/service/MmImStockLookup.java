package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.wm.api.ImStockLookup;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Answers the warehouse's question about book stock per storage location (reconciliation of bin stock with Inventory Management). Read only. */
@Component
public class MmImStockLookup implements ImStockLookup {
    private final RecordStores stores;

    public MmImStockLookup(RecordStores stores) { this.stores = stores; }

    @Override
    public List<Row> stockAt(String plant, String storageLocation) {
        List<Row> out = new ArrayList<>();
        for (Doc r : stores.of("mm").list(RecordStore.Query.of(StockService.STOCK).limit(50000))) {
            if (!plant.equals(Data.str(r.data(), "plant")) || !storageLocation.equals(Data.str(r.data(), "storageLocation"))) continue;
            long q = Data.lng(r.data(), "qtyMilli");
            if (q != 0) out.add(new Row(Data.str(r.data(), "material"), q));
        }
        return out;
    }
}
