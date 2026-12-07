package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creating sourcing documents from other sourcing documents through the document engine, as the caller (SRC-001: an RFI or RFP leads on to an RFQ with the shortlisted suppliers). */
@Service
public class SrcFlows {
    private final DocEngine engine;
    private final SrcKit kit;

    public SrcFlows(DocEngine engine, SrcKit kit) {
        this.engine = engine;
        this.kit = kit;
    }

    /**
     * A draft follow-up event of a closed or completed RFI/RFP: the best {@code topN} suppliers by questionnaire score (disqualified ones never go through) are invited;
     * an RFQ copies the lines of its parent. The parent must have been evaluated.
     */
    @Transactional
    public Doc followUp(String parent, String rfxType, int topN, String title, String deadline, Principal by) {
        Doc p = engine.get("src", SrcDocTypes.RFQ, parent, by);
        if (!List.of("CLOSED", "COMPLETED").contains(p.status())) throw new PlatformException.Conflict("Event " + p.number() + " is " + p.status() + "; close it and evaluate the answers first.");
        if (!List.of("RFP", "RFQ").contains(rfxType)) throw new PlatformException.Invalid("A follow-up event is an RFP or an RFQ.");
        if (topN < 1 || topN > 50) throw new PlatformException.Invalid("Choose how many suppliers go through (1 to 50).");
        List<Doc> scored = new ArrayList<>();
        for (Doc r : kit.core().byField(SrcDocTypes.RFXRESP, "rfq", p.number())) if ("SCORED".equals(r.status()) && !Data.bool(r.data(), "disqualified")) scored.add(r);
        if (scored.isEmpty()) throw new PlatformException.Invalid("No evaluated, qualifying response to carry forward; score the questionnaire responses first.");
        scored.sort(Comparator.comparingLong((Doc r) -> -Data.lng(r.data(), "scoreBp")).thenComparing(Doc::number));
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", p.companyCode()); h.put("title", title == null || title.isBlank() ? "Follow-up of " + p.number() : title); h.put("currency", Data.str(p.data(), "currency"));
        h.put("docDate", kit.core().today().toString()); h.put("deadline", deadline); h.put("rfxType", rfxType); h.put("parentEvent", p.number());
        for (String k : List.of("plant", "category", "description")) if (Data.str(p.data(), k) != null) h.put(k, Data.str(p.data(), k));
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(p.data())) lines.add(Data.mapOf("material", Data.str(l, "material"), "qty", l.get("qty"), "uom", Data.str(l, "uom")));
        if (lines.isEmpty()) throw new PlatformException.Invalid("The event has no lines to carry forward; create the follow-up event by hand.");
        Doc next = engine.create("src", SrcDocTypes.RFQ, h, lines, by);
        for (int i = 0; i < Math.min(topN, scored.size()); i++) engine.transition("src", SrcDocTypes.RFQ, next.number(), "invite", Map.of("vendor", Data.str(scored.get(i).data(), "vendor")), by);
        engine.follow(p, "SRC_RFQ", next.number(), p.companyCode(), by.username());
        return engine.get("src", SrcDocTypes.RFQ, next.number(), by);
    }
}
