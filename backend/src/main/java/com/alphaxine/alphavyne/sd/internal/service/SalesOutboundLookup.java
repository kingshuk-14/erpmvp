package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.wm.api.OutboundDemandLookup;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Answers the warehouse's questions about outbound demand: draft deliveries (cross-dock candidates) and whether a reference is a real delivery or sales order. */
@Component
public class SalesOutboundLookup implements OutboundDemandLookup {
    private final RecordStores stores;

    public SalesOutboundLookup(RecordStores stores) { this.stores = stores; }

    @Override
    public List<Line> openDeliveryLines(String plant, String storageLocation) {
        List<Line> out = new ArrayList<>();
        for (Doc dl : stores.of("sd").list(RecordStore.Query.of(SdDocTypes.DELIVERY).status("DRAFT").limit(5000))) {
            if (!plant.equals(Data.str(dl.data(), "plant")) || !storageLocation.equals(Data.str(dl.data(), "storageLocation"))) continue;
            Doc so = stores.of("sd").find(SdDocTypes.ORDER, Data.str(dl.data(), "salesOrder")).orElse(null);
            if (so == null) continue;
            for (Map<String, Object> l : Data.lines(dl.data()))
                for (Map<String, Object> ol : Data.lines(so.data()))
                    if (Data.lng(ol, "lineNo") == Data.lng(l, "soLine")) out.add(new Line(dl.number(), Data.str(ol, "material"), Qty.milli(l, "qty")));
        }
        return out;
    }

    @Override
    public boolean exists(String reference) {
        Doc dl = stores.of("sd").find(SdDocTypes.DELIVERY, reference).orElse(null);
        if (dl != null) return !"CANCELLED".equals(dl.status());
        Doc so = stores.of("sd").find(SdDocTypes.ORDER, reference).orElse(null);
        return so != null && !"CANCELLED".equals(so.status());
    }
}
