package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SupplierInvoiceCreator;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Materials' side of SRC-046: a draft vendor invoice from an accepted portal invoice. It is only a draft; matching, tolerances and posting are those of invoice verification. */
@Component
public class DraftInvoiceCreator implements SupplierInvoiceCreator {
    private final Supplier<DocEngine> engines;
    private final RecordStores stores;
    private final Clock clock;

    @Autowired
    public DraftInvoiceCreator(@Lazy DocEngine engine, RecordStores stores, Clock clock) { this(() -> engine, stores, clock); }

    public DraftInvoiceCreator(Supplier<DocEngine> engines, RecordStores stores, Clock clock) { this.engines = engines; this.stores = stores; this.clock = clock; }

    @Override
    public String createDraft(Request r, Principal by) {
        Doc po = stores.of("mm").find(MmDocTypes.PO, r.po()).orElseThrow(() -> new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Purchase order " + r.po() + " does not exist."));
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", po.companyCode()); h.put("po", r.po()); h.put("vendor", r.vendor()); h.put("invoiceNumber", r.invoiceNumber()); h.put("invoiceDate", r.invoiceDate()); h.put("docDate", LocalDate.now(clock).toString());
        h.put("currency", r.currency()); h.put("grossAmount", r.grossAmount()); if (r.reverseCharge()) h.put("reverseCharge", true);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Line l : r.lines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("poLine", l.poLine()); m.put("qty", Qty.of(l.qtyMilli())); m.put("unitPrice", l.unitPrice()); if (l.taxAmount() != 0) m.put("taxAmount", l.taxAmount());
            lines.add(m);
        }
        return engines.get().create("mm", MmDocTypes.IV, h, lines, by).number();
    }
}
