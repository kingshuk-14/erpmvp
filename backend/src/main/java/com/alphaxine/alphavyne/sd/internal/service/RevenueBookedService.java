package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.sd.api.RevenueBookedApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

/** What billing has credited to revenue (A-1301), per document: project invoices, service invoices, credit and debit memos released from requests. Read only. */
@Service
public class RevenueBookedService implements RevenueBookedApi {
    private final RecordStores stores;

    public RevenueBookedService(RecordStores stores) { this.stores = stores; }

    @Override
    public List<Booked> booked(String companyCode, LocalDate to) {
        RecordStore s = stores.of("sd");
        List<Booked> out = new ArrayList<>();
        for (Doc b : s.list(RecordStore.Query.of(SdDocTypes.PROJBILL).company(companyCode).status("POSTED").limit(1_000_000))) {
            if (b.docDate() == null || b.docDate().isAfter(to)) continue;
            long rev;
            if (b.data().get("revenueBooked") != null) rev = Data.lng(b.data(), "revenueBooked");
            else rev = Data.lng(b.data(), "net") + (b.data().get("retentionBooked") == null ? 0 : Data.lng(b.data(), "retentionBooked"));
            out.add(new Booked(b.number(), SdDocTypes.PROJBILL, b.docDate(), Data.str(b.data(), "project"), null, rev, b.currency(), b.companyCode()));
        }
        for (Doc b : s.list(RecordStore.Query.of(SdRevenue.SVCINV).company(companyCode).status("POSTED").limit(1_000_000))) {
            if (b.docDate() == null || b.docDate().isAfter(to)) continue;
            out.add(new Booked(b.number(), SdRevenue.SVCINV, b.docDate(), Data.str(b.data(), "project"), Data.str(b.data(), "revenueContract"), Data.lng(b.data(), "net"), b.currency(), b.companyCode()));
        }
        for (Doc b : s.list(RecordStore.Query.of(SdRevenue.BILLREQ).company(companyCode).status("RELEASED").limit(1_000_000))) {
            if (b.docDate() == null || b.docDate().isAfter(to)) continue;
            long net = Data.lng(b.data(), "net");
            out.add(new Booked(b.number(), SdRevenue.BILLREQ, b.docDate(), Data.str(b.data(), "project"), Data.str(b.data(), "revenueContract"), "CREDIT".equals(Data.str(b.data(), "requestType")) ? -net : net, b.currency(), b.companyCode()));
        }
        out.sort(Comparator.comparing(Booked::date).thenComparing(Booked::document));
        return out;
    }
}
