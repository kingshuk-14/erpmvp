package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Wave W4 hand-offs of Plant Maintenance run as the signed-in user (PM-R59 mass close of completed orders). */
@Service
public class PmW4Flows {
    private final DocEngine engine;
    private final Clock clock;

    public PmW4Flows(DocEngine engine, Clock clock) { this.engine = engine; this.clock = clock; }

    /** Settles (closes the cost of) every completed order of the company completed on or before the date; an order that cannot be settled is reported, not skipped silently. */
    @Transactional
    public Map<String, Object> settleRun(String company, LocalDate completedUntil, Principal by) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Company code is required.");
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        LocalDate until = completedUntil == null ? LocalDate.now(clock) : completedUntil;
        List<String> settled = new ArrayList<>();
        Map<String, String> failed = new LinkedHashMap<>();
        for (Doc o : engine.list("pm", PmDocTypes.ORDER, RecordStore.Query.of(PmDocTypes.ORDER).company(company).status("COMPLETED").limit(5000), by)) {
            String done = Data.str(o.data(), "completedOn");
            if (done != null && LocalDate.parse(done).isAfter(until)) continue;
            try { engine.transition("pm", PmDocTypes.ORDER, o.number(), "settle", Map.of(), by); settled.add(o.number()); }
            catch (PlatformException e) { failed.put(o.number(), e.getMessage()); }
        }
        return Data.mapOf("settled", settled, "failed", failed);
    }
}
