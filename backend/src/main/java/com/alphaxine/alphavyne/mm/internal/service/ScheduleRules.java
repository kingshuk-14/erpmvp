package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.ContractPricing;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Validation of delivery schedules (MM-004): an active contract of the same company, only its materials, delivery dates inside its validity, and within its maximum quantities. */
@Component
public class ScheduleRules implements DocHook {
    private final ContractPricing contracts;
    private final ContractConsumption consumption;

    public ScheduleRules(RecordStores stores, ContractPricing contracts, Clock clock) { this.contracts = contracts; this.consumption = new ContractConsumption(stores, contracts, clock); }

    @Override public String module() { return "mm"; }

    @Override public String kind() { return MmScheduleTypes.SCHEDULE; }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String number = Data.str(d.data(), "contract");
        ContractPricing.Contract c = contracts.contract(number).orElseThrow(() -> new PlatformException.Invalid("Contract " + number + " does not exist."));
        List<String> errors = new ArrayList<>();
        if (!"ACTIVE".equals(c.status())) errors.add("Contract " + number + " is " + c.status() + "; only an active contract can be scheduled.");
        if (!c.companyCode().equals(d.companyCode())) errors.add("Contract " + number + " belongs to company code " + c.companyCode() + ".");
        Map<String, Long> mine = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "lineNo"), q = Qty.milli(l, "qty");
            String material = Data.str(l, "material");
            if (c.lines().stream().noneMatch(x -> x.material().equals(material))) errors.add("Line " + no + ": material " + material + " is not on contract " + number + ".");
            if (q <= 0) errors.add("Line " + no + ": the quantity must be greater than zero.");
            LocalDate due = LocalDate.parse(Data.str(l, "deliveryDate"));
            if (due.isBefore(c.validFrom()) || due.isAfter(c.validTo())) errors.add("Line " + no + ": the delivery date " + due + " is outside the validity of the contract (" + c.validFrom() + " to " + c.validTo() + ").");
            l.put("qtyMilli", q);
            mine.merge(material, q, Long::sum);
            lines.add(l);
        }
        if (lines.isEmpty()) errors.add("Add at least one delivery date.");
        if (errors.isEmpty()) errors.addAll(consumption.overrun(c, mine, consumption.ordered(number, null), consumption.scheduled(number, d.number())));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines);
        return d.withData(m);
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return "mark_released".equals(action) ? d.put("po", Data.str(params, "po")) : d;
    }
}
