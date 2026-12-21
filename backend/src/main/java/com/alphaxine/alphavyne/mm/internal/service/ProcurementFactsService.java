package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Purchasing history for sourcing (spend, scorecards, risk, maverick spend): a read-only view of released purchase orders and their posted receipts. */
@Service
public class ProcurementFactsService implements ProcurementFacts {
    private final RecordStores stores;

    public ProcurementFactsService(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("mm"); }

    @Override
    public List<OrderLine> orderLines(LocalDate from, LocalDate to) {
        Map<String, List<Doc>> receiptsByPo = new HashMap<>();
        for (Doc gr : store().list(RecordStore.Query.of(MmDocTypes.GR).status("POSTED").limit(100000))) receiptsByPo.computeIfAbsent(Data.str(gr.data(), "po"), k -> new ArrayList<>()).add(gr);
        List<OrderLine> out = new ArrayList<>();
        for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).limit(100000))) {
            if ("DRAFT".equals(po.status()) || "CANCELLED".equals(po.status())) continue;
            LocalDate date = po.docDate();
            if (date != null && ((from != null && date.isBefore(from)) || (to != null && date.isAfter(to)))) continue;
            List<Doc> grs = new ArrayList<>(receiptsByPo.getOrDefault(po.number(), List.of()));
            grs.sort(Comparator.comparing(Doc::docDate, Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(Doc::number));
            for (Map<String, Object> l : Data.lines(po.data())) {
                long no = Data.lng(l, "lineNo"), ordered = Data.lng(l, "qtyMilli");
                long running = 0;
                LocalDate full = null;
                for (Doc gr : grs) {
                    for (Map<String, Object> gl : Data.lines(gr.data())) if (Data.lng(gl, "poLine") == no) running += Qty.milli(gl, "qty");
                    if (running >= ordered && ordered > 0 && full == null) full = gr.docDate();
                }
                if (Data.lng(l, "receivedMilli") < ordered) full = null;   // a reversed receipt: not fully received any more
                String dd = Data.str(l, "deliveryDate");
                out.add(new OrderLine(po.number(), no, po.companyCode(), Data.str(po.data(), "plant"), Data.str(po.data(), "vendor"), Data.str(l, "material"), Data.str(l, "uom"), ordered,
                        Data.lng(l, "unitPrice"), Data.lng(l, "netAmount"), po.currency(), date, dd == null ? null : LocalDate.parse(dd), Data.str(l, "contract"), po.status(),
                        Data.lng(l, "receivedMilli"), Data.lng(l, "invoicedMilli"), full, po.createdBy()));
            }
        }
        return out;
    }

    @Override
    public List<CostLine> costLines(LocalDate from, LocalDate to) {
        List<CostLine> out = new ArrayList<>();
        for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).limit(100000))) {
            if ("DRAFT".equals(po.status()) || "CANCELLED".equals(po.status())) continue;
            LocalDate date = po.docDate();
            if (date != null && ((from != null && date.isBefore(from)) || (to != null && date.isAfter(to)))) continue;
            for (Map<String, Object> l : Data.lines(po.data()))
                out.add(new CostLine(po.number(), Data.lng(l, "lineNo"), po.companyCode(), Data.str(po.data(), "vendor"), Data.str(l, "material"), Data.str(l, "serviceType"), Data.str(l, "uom"), Data.lng(l, "qtyMilli"), Data.lng(l, "receivedMilli"),
                        Data.lng(l, "unitPrice"), Data.lng(l, "netAmount"), po.currency(), date, Data.str(l, "contract"), po.status(), Data.str(l, "costObjectType"), Data.str(l, "costObject"), Data.str(l, "wbs"), Data.str(l, "internalOrder")));
        }
        return out;
    }

    @Override
    public Optional<String> vendorOfReceipt(String goodsReceipt) {
        return store().find(MmDocTypes.GR, goodsReceipt).flatMap(gr -> store().find(MmDocTypes.PO, Data.str(gr.data(), "po"))).map(po -> Data.str(po.data(), "vendor"));
    }

    @Override
    public List<NonPoInvoice> nonPoInvoices(LocalDate from, LocalDate to) {
        List<NonPoInvoice> out = new ArrayList<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of(com.alphaxine.alphavyne.fi.api.FiA2Pay.NONPO_INVOICE).status("POSTED").limit(100000))) {
            LocalDate date = d.docDate();
            if (date == null || (from != null && date.isBefore(from)) || (to != null && date.isAfter(to))) continue;
            long net = 0;
            String cat = null;
            for (Map<String, Object> l : Data.lines(d.data())) { net += Data.lng(l, "net"); if (cat == null) cat = Data.str(l, "category"); }
            out.add(new NonPoInvoice(d.number(), d.companyCode(), Data.str(d.data(), "vendor"), date, net, d.currency(), cat));
        }
        return out;
    }
}
