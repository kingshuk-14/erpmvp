package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.src.api.QualityFacts;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Inspection results of goods receipts and supplier non-conformances for the sourcing scorecard (read-only). */
@Service
public class QualityFactsService implements QualityFacts {
    private final RecordStores stores;

    private final SupplierQualityService scorecards;

    public QualityFactsService(RecordStores stores, ConfigApi config) { this.stores = stores; this.scorecards = new SupplierQualityService(stores, config); }

    @Override public Optional<Long> supplierQualityBp(String supplier, LocalDate from, LocalDate to) { return scorecards.qualityBp(supplier, from, to); }

    private RecordStore store() { return stores.of("qm"); }

    private static LocalDate day(Doc d) { return d.createdAt().atZone(ZoneOffset.UTC).toLocalDate(); }

    @Override
    public List<ReceiptLot> receiptLots(LocalDate from, LocalDate to) {
        List<ReceiptLot> out = new ArrayList<>();
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).limit(100000))) {
            if (!"GOODS_RECEIPT".equals(Data.str(l.data(), "origin"))) continue;
            LocalDate d = day(l);
            if ((from != null && d.isBefore(from)) || (to != null && d.isAfter(to))) continue;
            out.add(new ReceiptLot(l.number(), Data.str(l.data(), "material"), Data.str(l.data(), "reference"), Qty.milli(l.data(), "qty"), l.status(), d));
        }
        return out;
    }

    @Override
    public List<Ncr> nonConformances(String supplier) {
        List<Ncr> out = new ArrayList<>();
        for (Doc n : store().list(RecordStore.Query.of(QmDocTypes.NCR).limit(100000))) {
            String s = Data.str(n.data(), "supplier");
            if (supplier != null && !supplier.equals(s)) continue;
            out.add(new Ncr(n.number(), s, Data.str(n.data(), "severity"), n.status(), day(n)));
        }
        return out;
    }
}
