package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.Tracking.Track;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.InspectionApi;
import com.alphaxine.alphavyne.qm.api.QualityStockLink;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Incoming inspection at goods receipt (MM-009). With config {@code mm.gr.inspect_when_plan} on, a received line whose material has an active goods-receipt inspection
 * plan is booked into the quality-inspection storage location (valuation and accounting are unchanged; the stock is just not available) and an inspection lot opens.
 * The usage decision of that lot calls back here ({@link QualityStockLink}): accept and accept-with-deviation release the stock to the storage location of the
 * receipt, reject moves it to blocked stock. The receipt line records where its stock is ({@code stockSloc}), so a reversal takes it from there.
 */
@Service
public class QualityReceipt implements QualityStockLink {
    private final RecordStores stores;
    private final StockService stock;
    private final ConfigApi config;
    private final Clock clock;

    public QualityReceipt(RecordStores stores, StockService stock, ConfigApi config, Clock clock) {
        this.stores = stores;
        this.stock = stock;
        this.config = config;
        this.clock = clock;
    }

    private RecordStore store() { return stores.of("mm"); }

    boolean enabled() { return config.bool(MmConfigKeys.INSPECT_AT_GR, null); }

    /** True when this line must go to quality stock: the switch is on and the material has an active goods-receipt plan. */
    boolean inspect(InspectionApi inspection, String material, String plant, String supplier, String receipt) { return inspection != null && enabled() && inspection.inspectionRequired(material, plant, "GOODS_RECEIPT", supplier, receipt); }

    String qualitySloc() { return stock.qualitySloc(); }

    @Override
    public void decided(String reference, String lot, String material, String plant, Decision decision, String actor) {
        Doc gr = store().findForUpdate(MmDocTypes.GR, reference).orElse(null);
        if (gr == null) return;
        List<Map<String, Object>> lines = Data.lines(gr.data());
        boolean changed = false;
        for (Map<String, Object> l : lines) {
            if (!Data.bool(l, "inQuality") || Data.bool(l, "qualityDone") || !lot.equals(Data.str(l, "qmLot")) || !material.equals(Data.str(l, "material"))) continue;
            String dest = decision == Decision.BLOCK ? stock.blockedSloc() : Data.str(l, "targetSloc");
            stock.moveFromQuality(material, plant, dest, Qty.milli(l, "qty"), "QM:" + lot, actor, Track.of(l));
            l.put("qualityDone", true); l.put("qualityDecision", decision.name()); l.put("stockSloc", dest);
            changed = true;
        }
        if (!changed) return;
        Map<String, Object> m = new LinkedHashMap<>(gr.data());
        m.put("lines", lines);
        store().update(new Doc(gr.id(), gr.kind(), gr.number(), gr.companyCode(), gr.status(), gr.partnerId(), gr.docDate(), gr.currency(), gr.amount(), m, gr.createdBy(), gr.createdAt(), actor, Instant.now(clock), gr.version()));
    }

    @Override
    public boolean holdsStock(String reference, String lot, String material) {
        return store().find(MmDocTypes.GR, reference).map(gr -> {
            for (Map<String, Object> l : Data.lines(gr.data())) if (Data.bool(l, "inQuality") && !Data.bool(l, "qualityDone") && lot.equals(Data.str(l, "qmLot")) && material.equals(Data.str(l, "material"))) return true;
            return false;
        }).orElse(false);
    }

    /** Lines of the receipt that are still in quality inspection (lot numbers), for refusing a reversal. */
    List<String> openLots(Doc gr) {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(gr.data())) if (Data.bool(l, "inQuality") && !Data.bool(l, "qualityDone")) out.add(Data.str(l, "qmLot"));
        return out;
    }
}
