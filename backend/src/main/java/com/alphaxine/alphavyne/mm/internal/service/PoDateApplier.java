package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.src.api.OrderChangeApplier;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Materials' side of SRC-044: sets the supplier's promised delivery date on the order lines that are not yet fully received. A date change only; quantities, prices and the status are untouched. */
@Component
public class PoDateApplier implements OrderChangeApplier {
    private final RecordStores stores;
    private final AuditLog audit;

    public PoDateApplier(RecordStores stores, AuditLog audit) { this.stores = stores; this.audit = audit; }

    @Override
    public int applyPromisedDate(String po, String promisedDate, String actor) {
        LocalDate.parse(promisedDate);
        Doc d = stores.of("mm").findForUpdate(MmDocTypes.PO, po).orElseThrow(() -> new PlatformException.NotFound("Purchase order " + po + " does not exist."));
        if (!List.of("DRAFT", "RELEASED", "PARTIALLY_RECEIVED").contains(d.status())) throw new PlatformException.Conflict("Purchase order " + po + " is " + d.status() + "; its dates cannot be changed.");
        int n = 0;
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            Map<String, Object> c = new LinkedHashMap<>(l);
            long received = l.get("receivedMilli") == null ? 0 : Data.lng(l, "receivedMilli"), ordered = l.get("qtyMilli") != null ? Data.lng(l, "qtyMilli") : Qty.milli(l, "qty");
            if (received < ordered && !promisedDate.equals(Data.str(l, "deliveryDate"))) { c.put("deliveryDate", promisedDate); n++; }
            lines.add(c);
        }
        if (n == 0) return 0;
        stores.of("mm").update(d.put("lines", lines));
        audit.record(AuditEvent.of(actor, "mm", "PO_DELIVERY_DATE_SET", MmDocTypes.PO, po).withDetail("promised date " + promisedDate + " on " + n + " line(s) from the supplier's accepted proposal"));
        return n;
    }
}
