package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.mm.api.SupplyForecast;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Open production orders as expected receipts of their product, dated by the finish-by date (the order date when none is set). */
@Component
public class ProductionSupply implements SupplyForecast {
    private final RecordStores stores;

    private final SchedulingService scheduling;

    public ProductionSupply(RecordStores stores, SchedulingService scheduling) { this.stores = stores; this.scheduling = scheduling; }

    @Override public java.util.Optional<LocalDate> capableToProduce(String material, String plant, long qtyMilli, LocalDate from) { return scheduling.finishDate(material, plant, qtyMilli, from); }

    @Override public List<Receipt> receipts(String material, String plant) {
        List<Receipt> out = new ArrayList<>();
        for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).data("plant", plant).limit(100000))) {
            if (!List.of("CREATED", "RELEASED", "IN_PROGRESS").contains(o.status()) || !material.equals(Data.str(o.data(), "material"))) continue;
            long open = Data.lng(o.data(), "qtyMilli") - Data.lng(o.data(), "receivedMilli");
            String d = Data.str(o.data(), "scheduledFinish") != null ? Data.str(o.data(), "scheduledFinish") : Data.str(o.data(), "dueDate") != null ? Data.str(o.data(), "dueDate") : o.docDate() == null ? null : o.docDate().toString();
            if (open > 0 && d != null) out.add(new Receipt(LocalDate.parse(d), open, o.number()));
        }
        return out;
    }
}
