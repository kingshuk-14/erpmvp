package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Hand-offs of wave 9b, run as the signed-in user: all results of an inspection lot in one go (the inspector's page), a supplier claim from a non-conformance report. */
@Service
public class QmExtFlows {
    /** One result of a characteristic line: a measured value (quantitative) or a verdict (qualitative). */
    public record Result(long line, Object value, String verdict, String note, String instrument, Long defectiveUnits) {}

    private final DocEngine engine;

    public QmExtFlows(DocEngine engine) { this.engine = engine; }

    /**
     * Records the results one after the other as ordinary {@code record} actions of the lot, in one transaction: the first refusal (a limit not given, an instrument that is locked out or
     * overdue, a lot that is no longer open) refuses all of them, so a half-saved sheet cannot be left behind. Returns the lot.
     */
    @Transactional
    public Doc recordResults(String lot, List<Result> results, Principal by) {
        if (results == null || results.isEmpty()) throw new PlatformException.Invalid("Enter at least one result.");
        Doc d = null;
        for (Result r : results) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("line", r.line());
            if (r.value() != null && !String.valueOf(r.value()).isBlank()) p.put("value", r.value());
            if (r.verdict() != null && !r.verdict().isBlank()) p.put("verdict", r.verdict());
            if (r.note() != null && !r.note().isBlank()) p.put("note", r.note());
            if (r.instrument() != null && !r.instrument().isBlank()) p.put("instrument", r.instrument());
            if (r.defectiveUnits() != null) p.put("defectiveUnits", r.defectiveUnits());
            d = engine.transition("qm", QmDocTypes.LOT, lot, "record", p, by);
        }
        return d;
    }

    /** A draft supplier claim prefilled from the report: supplier, lot, material and quantity. The claim type and reason are still the quality engineer's. */
    @Transactional
    public Doc claimFromNcr(String ncr, Map<String, Object> body, Principal by) {
        String claimType = Data.str(body, "claimType"), reason = Data.str(body, "reason");
        if (claimType == null || claimType.isBlank()) throw new PlatformException.Invalid("Say what is claimed (return to vendor, credit note, replacement or rework at the supplier).");
        Doc n = engine.get("qm", QmDocTypes.NCR, ncr, by);
        if (Data.str(n.data(), "supplier") == null) throw new PlatformException.Invalid("Report " + n.number() + " names no supplier; a claim goes to the supplier the defect came from.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("ncr", n.number()); h.put("supplier", Data.str(n.data(), "supplier")); h.put("claimType", claimType);
        h.put("reason", reason == null || reason.isBlank() ? "Non-conformance " + n.number() + ": " + Data.str(n.data(), "title") : reason);
        Object qty = body.get("quantity") != null ? body.get("quantity") : n.data().get("quantity");
        if (qty != null) h.put("quantity", qty);
        if (body.get("claimAmount") != null) h.put("claimAmount", body.get("claimAmount"));
        if (Data.str(body, "currency") != null) h.put("currency", Data.str(body, "currency"));
        Doc c = engine.create("qm", QmDocTypes.SUPCLAIM, h, List.of(), by);
        engine.follow(n, QmDocTypes.SUPCLAIM, c.number(), null, by.username());
        return c;
    }
}
