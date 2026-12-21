package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.CashCommitments;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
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

/**
 * Purchase commitments for the cash forecast (FI-011): the value of every released purchase order line that is not invoiced yet (ordered minus invoiced quantity at the order price, net of tax),
 * expected at the line's delivery date, else the order date. Goods received but not invoiced are included (they are a liability that will be paid), invoiced quantities are not (they are
 * open vendor items). Company currency only: purchase orders are placed in the company currency.
 */
@Component
public class PurchaseCommitments implements CashCommitments {
    private final RecordStores stores;

    public PurchaseCommitments(RecordStores stores) { this.stores = stores; }

    @Override public String name() { return "Open purchase orders"; }

    @Override
    public List<Commitment> open(String companyCode, LocalDate asOf) {
        List<Commitment> out = new ArrayList<>();
        for (String status : List.of("RELEASED", "PARTIALLY_RECEIVED", "RECEIVED")) {
            for (Doc po : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.PO).company(companyCode).status(status).limit(5000))) {
                long open = 0;
                LocalDate expected = null;
                for (Map<String, Object> l : Data.lines(po.data())) {
                    long left = Data.lng(l, "qtyMilli") - Data.lng(l, "invoicedMilli");
                    if (left <= 0) continue;
                    open += Qty.value(left, Data.lng(l, "unitPrice"));
                    String d = Data.str(l, "deliveryDate");
                    LocalDate ld = d == null ? null : LocalDate.parse(d);
                    if (ld != null && (expected == null || ld.isAfter(expected))) expected = ld;   // the whole order is paid once its last line is delivered and invoiced
                }
                if (open <= 0) continue;
                if (expected == null) expected = po.docDate() == null ? asOf : po.docDate();
                out.add(new Commitment("MM_PO", po.number(), Data.str(po.data(), "vendor"), expected, open, "OUT"));
            }
        }
        return out;
    }
}
