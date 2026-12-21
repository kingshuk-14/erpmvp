package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import java.time.LocalDate;
import java.util.Map;

/**
 * A-342: the purchasing price condition (created by an award hand-off) is the default source of a manually created order's price. This looks up the condition that applies
 * (vendor, material, validity, plant over general, largest scale not above the quantity), exactly like {@code AwardHandoffService.priceFor} but without a principal, because the
 * order hook runs for the caller already. Returns 0 when no condition applies (then any price is allowed: there is nothing to override).
 */
final class PriceOverride {
    static final String PERMISSION = "mm.po.price_override";

    private PriceOverride() {}

    static long conditionPrice(RecordStore store, String vendor, String material, String plant, LocalDate on, long qtyMilli) {
        if (vendor == null || material == null) return 0;
        Doc best = null;
        for (Doc c : store.list(RecordStore.Query.of(MmAwardTypes.PRICECOND).data("material", material).limit(10000))) {
            if (!"ACTIVE".equals(c.status()) || !vendor.equals(Data.str(c.data(), "vendor"))) continue;
            String from = Data.str(c.data(), "validFrom"), to = Data.str(c.data(), "validTo");
            if (from != null && on.isBefore(LocalDate.parse(from))) continue;
            if (to != null && on.isAfter(LocalDate.parse(to))) continue;
            String p = Data.str(c.data(), "plant");
            if (p != null && !p.equals(plant)) continue;
            if (best == null || (p != null && Data.str(best.data(), "plant") == null)) best = c;
        }
        if (best == null) return 0;
        long price = Data.lng(best.data(), "unitPrice"), from = -1;
        for (Map<String, Object> s : Data.lines(best.data())) { long f = Qty.milli(s, "fromQty"); if (f <= qtyMilli && f > from) { from = f; price = Data.lng(s, "unitPrice"); } }
        return price;
    }
}
