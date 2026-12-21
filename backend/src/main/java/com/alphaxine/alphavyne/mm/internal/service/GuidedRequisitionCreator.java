package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.RequisitionCreator;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Materials' side of the guided request (SRC-059): Sourcing asks for a draft requisition through {@link RequisitionCreator} and Materials creates it with the caller's own permissions. */
@Component
public class GuidedRequisitionCreator implements RequisitionCreator {
    private final java.util.function.Supplier<DocEngine> engines;
    private final ConfigApi config;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public GuidedRequisitionCreator(@Lazy DocEngine engine, ConfigApi config, Clock clock) { this(() -> engine, config, clock); }

    public GuidedRequisitionCreator(java.util.function.Supplier<DocEngine> engines, ConfigApi config, Clock clock) { this.engines = engines; this.config = config; this.clock = clock; }

    @Override
    public String create(Request r, Principal by) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", r.companyCode()); h.put("plant", r.plant()); h.put("currency", r.currency()); h.put("docDate", LocalDate.now(clock).toString()); h.put("requester", r.requester()); h.put("note", r.note());
        List<Map<String, Object>> lines = new ArrayList<>();
        boolean objects = config.bool(MmW1.CFG_LINE_COST_OBJECTS, null);
        for (Line l : r.lines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("material", l.material()); m.put("qty", com.alphaxine.alphavyne.platform.common.records.Qty.of(l.qtyMilli())); m.put("uom", l.uom());
            if (l.estimatedPrice() != null) m.put("estimatedPrice", l.estimatedPrice());
            if (l.requiredDate() != null) m.put("requiredDate", l.requiredDate());
            if (objects && l.costObject() != null) { m.put("costObjectType", "COST_CENTER"); m.put("costObject", l.costObject()); }
            lines.add(m);
        }
        return engines.get().create("mm", MmDocTypes.PR, h, lines, by).number();
    }
}
