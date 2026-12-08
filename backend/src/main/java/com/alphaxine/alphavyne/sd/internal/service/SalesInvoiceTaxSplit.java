package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.InvoiceTaxSplit;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Publishes the net and separately shown tax of the customer invoices Sales holds (billing documents and project invoices) to Finance's TDS receivable (WP-02): found by the accounting document number. Read only. */
@Component
public class SalesInvoiceTaxSplit implements InvoiceTaxSplit {
    private final RecordStores stores;

    public SalesInvoiceTaxSplit(RecordStores stores) { this.stores = stores; }

    @Override
    public Optional<Split> find(String companyCode, String direction, String fiNumber) {
        if (!FiTds.RECEIVABLE.equals(direction) || companyCode == null || fiNumber == null) return Optional.empty();
        for (String kind : new String[] {SdDocTypes.BILLING, SdDocTypes.PROJBILL}) {
            for (Doc d : stores.of("sd").list(RecordStore.Query.of(kind).company(companyCode).data("fiNumber", fiNumber).limit(5))) {
                if ("CANCELLED".equals(d.status())) continue;
                return Optional.of(new Split(kind, d.number(), Data.lng(d.data(), "net"), Data.lng(d.data(), "tax")));
            }
        }
        return Optional.empty();
    }
}
