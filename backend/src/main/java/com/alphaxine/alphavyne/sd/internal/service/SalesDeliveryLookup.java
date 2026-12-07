package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.qm.api.DeliveryLookup;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Answers Quality's question about a delivery (warranty claims name the delivery the unit was sold on): status, customer, goods issue date and the materials, read through the sales order lines. */
@Component
public class SalesDeliveryLookup implements DeliveryLookup {
    private final RecordStores stores;

    public SalesDeliveryLookup(RecordStores stores) { this.stores = stores; }

    @Override
    public java.util.Optional<Delivery> find(String reference) {
        Doc dl = stores.of("sd").find(SdDocTypes.DELIVERY, reference).orElse(null);
        if (dl == null) return java.util.Optional.empty();
        Doc so = stores.of("sd").find(SdDocTypes.ORDER, Data.str(dl.data(), "salesOrder")).orElse(null);
        List<String> materials = new ArrayList<>();
        if (so != null) for (Map<String, Object> l : Data.lines(dl.data())) for (Map<String, Object> ol : Data.lines(so.data())) if (Data.lng(ol, "lineNo") == Data.lng(l, "soLine") && Data.str(ol, "material") != null && !materials.contains(Data.str(ol, "material"))) materials.add(Data.str(ol, "material"));
        return java.util.Optional.of(new Delivery(dl.number(), dl.status(), dl.partnerId(), dl.docDate() == null ? null : dl.docDate().toString(), materials));
    }
}
