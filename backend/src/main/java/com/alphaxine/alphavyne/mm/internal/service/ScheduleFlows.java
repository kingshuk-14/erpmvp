package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.ContractPricing;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Release of a delivery schedule (MM-004): one draft purchase order, a line per scheduled delivery, priced from the contract on the release date, with the delivery dates kept. */
@Service
public class ScheduleFlows {
    private final DocEngine engine;
    private final ContractPricing contracts;
    private final Clock clock;

    public ScheduleFlows(DocEngine engine, ContractPricing contracts, Clock clock) { this.engine = engine; this.contracts = contracts; this.clock = clock; }

    @Transactional
    public Doc release(String schedule, Principal by) {
        Doc s = engine.get("mm", MmScheduleTypes.SCHEDULE, schedule, by);
        if (!"DRAFT".equals(s.status())) throw new PlatformException.Conflict("Schedule " + schedule + " is " + s.status() + "; only a draft schedule can be released.");
        ContractPricing.Contract c = contracts.contract(Data.str(s.data(), "contract")).orElseThrow();
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) {
            String material = Data.str(l, "material");
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("material", material); o.put("qty", l.get("qty")); o.put("uom", c.lines().stream().filter(x -> x.material().equals(material)).findFirst().orElseThrow().uom());
            o.put("unitPrice", contracts.priceFor(c.number(), c.vendor(), material, today)); o.put("contract", c.number()); o.put("deliveryDate", Data.str(l, "deliveryDate"));
            lines.add(o);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", c.companyCode()); h.put("plant", Data.str(s.data(), "plant")); h.put("vendor", c.vendor()); h.put("docDate", today.toString()); h.put("currency", c.currency());
        h.put("note", "Delivery schedule " + s.number() + " against contract " + c.number());
        Doc po = engine.create("mm", MmDocTypes.PO, h, lines, by);
        engine.transition("mm", MmScheduleTypes.SCHEDULE, s.number(), "mark_released", Map.of("po", po.number()), by);
        engine.follow(s, "MM_PO", po.number(), c.companyCode(), by.username());
        return po;
    }
}
