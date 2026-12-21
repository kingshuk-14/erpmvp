package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Hand-offs into Quality: lots from posted goods receipts, non-conformance reports from rejected lots. Run as the signed-in user, so their rights apply to the documents read. */
@Service
public class QmFlows {
    private final DocEngine engine;
    private final QualityService quality;

    public QmFlows(DocEngine engine, QualityService quality) { this.engine = engine; this.quality = quality; }

    /** One lot per received PO line that has an active goods-receipt inspection plan; lines without a plan are skipped. Returns the first lot; a receipt with no inspectable line is refused. */
    @Transactional
    public Doc lotFromReceipt(String receipt, Principal by) {
        Doc gr = engine.get("mm", "GR", receipt, by);
        if (!"POSTED".equals(gr.status())) throw new PlatformException.Conflict("Goods receipt " + gr.number() + " is " + gr.status() + "; inspect posted receipts only.");
        Doc po = engine.get("mm", "PO", Data.str(gr.data(), "po"), by);
        String plant = Data.str(gr.data(), "plant");
        Optional<String> first = Optional.empty();
        for (Map<String, Object> l : Data.lines(gr.data())) {
            Map<String, Object> pl = Data.lines(po.data()).stream().filter(x -> Data.lng(x, "lineNo") == Data.lng(l, "poLine")).findFirst().orElse(null);
            if (pl == null) continue;
            if (Data.str(l, "qmLot") != null) { if (first.isEmpty()) first = Optional.of(Data.str(l, "qmLot")); continue; }   // already opened by the receipt itself (quality stock)
            Optional<String> lot = quality.createLot(Data.str(pl, "material"), plant, "GOODS_RECEIPT", gr.number(), Qty.milli(l.get("qty")), by.username(), Data.str(po.data(), "vendor"));
            if (first.isEmpty()) first = lot;
        }
        if (first.isEmpty()) throw new PlatformException.Invalid("No line of " + gr.number() + " has an active goods-receipt inspection plan.");
        Doc lot = engine.get("qm", QmDocTypes.LOT, first.get(), by);
        engine.follow(gr, QmDocTypes.LOT, lot.number(), null, by.username());
        return lot;
    }

    @Transactional
    public Doc ncrFromLot(String lot, Principal by) {
        Doc l = engine.get("qm", QmDocTypes.LOT, lot, by);
        if (!"REJECTED".equals(l.status()) && !"ACCEPTED_DEVIATION".equals(l.status())) throw new PlatformException.Conflict("Lot " + l.number() + " is " + l.status() + "; a non-conformance report follows a rejection or a deviation.");
        if (Data.str(l.data(), "ncr") != null) throw new PlatformException.Conflict("Lot " + l.number() + " already has non-conformance report " + Data.str(l.data(), "ncr") + " (opened when it was rejected).");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("title", "Lot " + l.number() + " " + l.status().toLowerCase().replace('_', ' ')); h.put("material", Data.str(l.data(), "material")); h.put("lot", l.number()); h.put("severity", "REJECTED".equals(l.status()) ? "MAJOR" : "MINOR");
        h.put("quantity", l.data().get("qty")); if (Data.str(l.data(), "supplier") != null) h.put("supplier", Data.str(l.data(), "supplier")); h.put("description", "Raised from inspection lot " + l.number() + ": " + (Data.str(l.data(), "decisionComment") == null ? "" : Data.str(l.data(), "decisionComment")));
        Doc n = engine.create("qm", QmDocTypes.NCR, h, List.of(), by);
        engine.follow(l, QmDocTypes.NCR, n.number(), null, by.username());
        return n;
    }
}
