package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.InvoiceTaxSplit;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Publishes the net and tax split of a posted non-PO vendor invoice or debit memo, so that the TDS payable engine can exclude the tax from the base (same contract as the PO invoice). */
@Component
public class NonPoInvoiceTaxSplit implements InvoiceTaxSplit {
    private final RecordStores stores;

    public NonPoInvoiceTaxSplit(RecordStores stores) { this.stores = stores; }

    @Override
    public Optional<Split> find(String companyCode, String direction, String fiNumber) {
        if (!FiTds.PAYABLE.equals(direction)) return Optional.empty();
        for (String kind : new String[] {NONPO_INVOICE, VENDOR_MEMO}) {
            for (Doc d : stores.of("fi").list(RecordStore.Query.of(kind).company(companyCode).status("POSTED").data("fiNumber", fiNumber).limit(2))) {
                long net = 0, tax = 0;
                for (Map<String, Object> l : Data.lines(d.data())) { net += Data.lng(l, "net"); tax += Data.lng(l, "tax"); }
                return Optional.of(new Split(kind, d.number(), net, tax));
            }
        }
        return Optional.empty();
    }
}
