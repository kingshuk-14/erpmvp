package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.InboundBookLookup;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Publishes the vendor invoices Materials holds to Finance's inbound tax document reconciliation (MM-012, MM-013): found by vendor and the vendor's own invoice number. Read only. */
@Component
public class VendorInvoiceBookLookup implements InboundBookLookup {
    private final RecordStores stores;

    public VendorInvoiceBookLookup(RecordStores stores) { this.stores = stores; }

    @Override
    public Optional<Booked> find(String companyCode, String partnerId, String supplierReference) {
        if (companyCode == null || partnerId == null || supplierReference == null) return Optional.empty();
        List<Doc> found = stores.of("mm").list(RecordStore.Query.of(MmDocTypes.IV).company(companyCode).partner(partnerId).data("invoiceNumber", supplierReference).limit(20)).stream()
                .filter(d -> !"CANCELLED".equals(d.status()) && !"REJECTED".equals(d.status())).toList();
        Doc d = found.stream().filter(x -> "POSTED".equals(x.status())).findFirst().orElse(found.isEmpty() ? null : found.get(0));
        if (d == null) return Optional.empty();
        long net = 0, tax = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            net += Qty.value(Qty.milli(l, "qty"), Data.lng(l, "unitPrice"));
            tax += l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
        }
        return Optional.of(new Booked("MM_IV", d.number(), d.currency(), net, tax, d.status()));
    }
}
