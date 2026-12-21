package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.src.api.ContractPricing;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a sourcing contract has been called off for (MM-004). Consumption is never stored: it is worked out from the purchase orders that name the contract on their lines
 * (every order that is not cancelled, so a draft order is already a commitment), and from the delivery schedules not yet released to an order. A contract line with a
 * maximum quantity cannot be exceeded: an order or schedule that would is refused. A maximum of zero means unlimited.
 */
public class ContractConsumption {
    private final RecordStores stores;
    private final ContractPricing contracts;
    private final Clock clock;

    public ContractConsumption(RecordStores stores, ContractPricing contracts, Clock clock) { this.stores = stores; this.contracts = contracts; this.clock = clock; }

    private RecordStore store() { return stores.of("mm"); }

    /** material -> {ordered, received, invoiced} in milli-units over the orders (not cancelled) that name the contract, leaving out {@code exceptPo}. */
    public Map<String, long[]> ordered(String contract, String exceptPo) {
        Map<String, long[]> out = new LinkedHashMap<>();
        for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).limit(200_000))) {
            if ("CANCELLED".equals(po.status()) || po.number().equals(exceptPo)) continue;
            for (Map<String, Object> l : Data.lines(po.data())) {
                if (!contract.equals(Data.str(l, "contract"))) continue;
                long[] a = out.computeIfAbsent(Data.str(l, "material"), k -> new long[3]);
                a[0] += Data.lng(l, "qtyMilli"); a[1] += Data.lng(l, "receivedMilli"); a[2] += Data.lng(l, "invoicedMilli");
            }
        }
        return out;
    }

    /** Net value (minor units) of the lines of the orders (not cancelled) that name the contract, leaving out {@code exceptPo}. */
    public long orderedValue(String contract, String exceptPo) {
        long sum = 0;
        for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).limit(200_000))) {
            if ("CANCELLED".equals(po.status()) || po.number().equals(exceptPo)) continue;
            for (Map<String, Object> l : Data.lines(po.data())) if (contract.equals(Data.str(l, "contract"))) sum += Data.lng(l, "netAmount");
        }
        return sum;
    }

    /** A message when this order would push the contract over its value cap (SRC-037 / MM-037); null when there is no cap or it holds. */
    public String valueOverrun(String contract, long mine, String exceptPo) {
        long cap = contracts.valueCap(contract);
        if (cap <= 0) return null;
        long used = orderedValue(contract, exceptPo);
        return used + mine > cap ? "Contract " + contract + ": this order (" + mine + ") on top of " + used + " already ordered would exceed its value cap " + cap + " (minor units)." : null;
    }

    /** Draft delivery schedules of the contract (not yet released to an order), per material, leaving out {@code exceptSchedule}. */
    public Map<String, Long> scheduled(String contract, String exceptSchedule) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Doc s : store().list(RecordStore.Query.of(MmScheduleTypes.SCHEDULE).status("DRAFT").data("contract", contract).limit(100_000))) {
            if (s.number().equals(exceptSchedule)) continue;
            for (Map<String, Object> l : Data.lines(s.data())) out.merge(Data.str(l, "material"), Qty.milli(l, "qty"), Long::sum);
        }
        return out;
    }

    /** Messages for every material whose quantity in {@code mine} (milli-units) would push the contract over its maximum. */
    public List<String> overrun(ContractPricing.Contract c, Map<String, Long> mine, Map<String, long[]> orderedByOthers, Map<String, Long> scheduledByOthers) {
        List<String> problems = new ArrayList<>();
        for (ContractPricing.ContractLine cl : c.lines()) {
            Long m = mine.get(cl.material());
            if (m == null || cl.maxQtyMilli() <= 0) continue;
            long used = orderedByOthers.getOrDefault(cl.material(), new long[3])[0] + scheduledByOthers.getOrDefault(cl.material(), 0L);
            if (used + m > cl.maxQtyMilli())
                problems.add("Material " + cl.material() + ": " + Qty.text(m) + " would exceed the maximum quantity " + Qty.text(cl.maxQtyMilli()) + " of contract " + c.number() + " (" + Qty.text(used) + " is already ordered or scheduled).");
        }
        return problems;
    }

    /** Per material: maximum, ordered, received, invoiced, scheduled and remaining; the open delivery dates of the orders; the schedules not yet released. */
    public Map<String, Object> status(String contract) {
        ContractPricing.Contract c = contracts.contract(contract).orElseThrow(() -> new PlatformException.NotFound("Contract " + contract + " not found."));
        Map<String, long[]> ordered = ordered(contract, null);
        Map<String, Long> scheduled = scheduled(contract, null);
        List<Object> lines = new ArrayList<>();
        for (ContractPricing.ContractLine cl : c.lines()) {
            long[] o = ordered.getOrDefault(cl.material(), new long[3]);
            long sch = scheduled.getOrDefault(cl.material(), 0L);
            lines.add(Data.mapOf("material", cl.material(), "uom", cl.uom(), "agreedPrice", cl.price(), "maxQtyMilli", cl.maxQtyMilli() > 0 ? cl.maxQtyMilli() : null, "orderedMilli", o[0], "receivedMilli", o[1], "invoicedMilli", o[2],
                    "scheduledMilli", sch, "remainingMilli", cl.maxQtyMilli() > 0 ? Math.max(0, cl.maxQtyMilli() - o[0] - sch) : null,
                    "utilisationBp", cl.maxQtyMilli() > 0 ? (o[0] + sch) * 10_000 / cl.maxQtyMilli() : null, "orderedValue", Qty.value(o[0], cl.price())));
        }
        LocalDate today = LocalDate.now(clock);
        List<Object> deliveries = new ArrayList<>();
        for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).limit(200_000))) {
            if ("CANCELLED".equals(po.status()) || "DRAFT".equals(po.status())) continue;
            for (Map<String, Object> l : Data.lines(po.data())) {
                if (!contract.equals(Data.str(l, "contract"))) continue;
                long open = Data.lng(l, "qtyMilli") - Data.lng(l, "receivedMilli");
                if (open <= 0) continue;
                String due = Data.str(l, "deliveryDate");
                deliveries.add(Data.mapOf("po", po.number(), "line", Data.lng(l, "lineNo"), "material", Data.str(l, "material"), "openMilli", open, "deliveryDate", due, "overdue", due != null && LocalDate.parse(due).isBefore(today)));
            }
        }
        deliveries.sort((a, b) -> String.valueOf(((Map<?, ?>) a).get("deliveryDate")).compareTo(String.valueOf(((Map<?, ?>) b).get("deliveryDate"))));
        List<Object> schedules = new ArrayList<>();
        for (Doc s : store().list(RecordStore.Query.of(MmScheduleTypes.SCHEDULE).data("contract", contract).limit(100_000))) schedules.add(Data.mapOf("schedule", s.number(), "status", s.status(), "lines", (long) Data.lines(s.data()).size(), "po", Data.str(s.data(), "po")));
        return Data.mapOf("contract", contract, "status", c.status(), "vendor", c.vendor(), "currency", c.currency(), "validFrom", c.validFrom().toString(), "validTo", c.validTo().toString(), "lines", lines, "openDeliveries", deliveries, "schedules", schedules);
    }
}
