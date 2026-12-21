package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Gap wave 4 hand-offs: batch of a lot from its goods receipt, notification items from lot defects. */
@Service
public class QmW4Flows {
    private final DocEngine engine;
    private final QualityService quality;
    private final QmW4Service w4;
    private final NumberingApi numbering;

    public QmW4Flows(DocEngine engine, QualityService quality, QmW4Service w4, NumberingApi numbering) { this.engine = engine; this.quality = quality; this.w4 = w4; this.numbering = numbering; }

    /** Copies batch and serial numbers of the receipt line that opened the lot onto the lot (origin goods receipt only; run as the signed-in user). */
    @Transactional
    public Doc batchFromReceipt(String lot, Principal by) {
        Doc l = engine.get("qm", QmDocTypes.LOT, lot, by);
        if (!"GOODS_RECEIPT".equals(Data.str(l.data(), "origin"))) throw new PlatformException.Invalid("Lot " + lot + " did not come from a goods receipt.");
        Doc gr = engine.get("mm", "GR", Data.str(l.data(), "reference"), by);
        for (Map<String, Object> line : Data.lines(gr.data()))
            if (lot.equals(Data.str(line, "qmLot"))) {
                String batch = Data.str(line, "batch"), serial = Data.str(line, "serials");
                if (batch == null && serial == null) throw new PlatformException.Invalid("The receipt line of lot " + lot + " carries no batch or serial number.");
                return quality.setLotBatch(lot, batch, serial, by.username());
            }
        throw new PlatformException.Invalid("Receipt " + gr.number() + " has no line that opened lot " + lot + ".");
    }

    @Transactional
    public List<String> itemsFromDefects(String ncr, Principal by) {
        engine.get("qm", QmDocTypes.NCR, ncr, by);
        return w4.itemsFromDefects(ncr, by.username(), numbering);
    }
}
