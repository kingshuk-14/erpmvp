package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creating sourcing events from other events through the document engine, as the caller (SRC-002: copy an event or start one from a template). */
@Service
public class SrcB2Flows {
    private final DocEngine engine;

    public SrcB2Flows(DocEngine engine) { this.engine = engine; }

    /**
     * A new draft event with the header terms and the lines of {@code source} (any status, so a template, a running or an old event). Suppliers are not copied: invite them on the
     * new event. The copy is never a template itself.
     */
    @Transactional
    public Doc copyEvent(String source, String title, String docDate, String deadline, Principal by) {
        Doc s = engine.get("src", SrcDocTypes.RFQ, source, by);
        if (docDate == null || deadline == null) throw new PlatformException.Invalid("Give the issue date and the response deadline of the new event.");
        Map<String, Object> h = new LinkedHashMap<>();
        for (String k : List.of("companyCode", "plant", "rfxType", "currency", "category", "description", "questionnaire", "sealed", "twoEnvelope")) if (s.data().get(k) != null) h.put(k, s.data().get(k));
        h.put("title", title == null || title.isBlank() ? Data.str(s.data(), "title") : title);
        h.put("docDate", docDate); h.put("deadline", deadline);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) {
            Map<String, Object> n = new LinkedHashMap<>();
            for (String k : List.of("material", "qty", "uom", "targetDate", "lineType", "description", "targetPrice", "lot")) if (l.get(k) != null) n.put(k, l.get(k));
            lines.add(n);
        }
        Doc copy = engine.create("src", SrcDocTypes.RFQ, h, lines, by);
        engine.follow(s, "SRC_RFQ", copy.number(), s.companyCode(), by.username());
        return copy;
    }
}
