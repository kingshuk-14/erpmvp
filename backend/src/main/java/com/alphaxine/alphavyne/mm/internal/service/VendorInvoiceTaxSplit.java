package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.InvoiceTaxSplit;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Publishes the net and separately shown tax of the posted vendor invoices Materials holds to Finance's TDS payable (WP-03): found by the accounting document number. Read only; nothing is guessed (no match = unknown split). */
@Component
public class VendorInvoiceTaxSplit implements InvoiceTaxSplit {
    private final RecordStores stores;

    public VendorInvoiceTaxSplit(RecordStores stores) { this.stores = stores; }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<Split> find(String companyCode, String direction, String fiNumber) {
        if (!FiTds.PAYABLE.equals(direction) || companyCode == null || fiNumber == null) return Optional.empty();
        for (Doc d : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.IV).company(companyCode).data("fiNumber", fiNumber).limit(5))) {
            if (!"POSTED".equals(d.status()) || !(d.data().get("match") instanceof Map<?, ?> m)) continue;
            return Optional.of(new Split(MmDocTypes.IV, d.number(), Data.lng((Map<String, Object>) m, "net"), Data.lng((Map<String, Object>) m, "tax")));
        }
        return Optional.empty();
    }
}
