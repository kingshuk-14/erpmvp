package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * MRP exception messages (PP-001, wave 9b): for the supply that already exists (production orders, firmed planned orders, purchase orders) compares its date with the
 * earliest requirement date of the product that the run found, and says what a planner should look at. It only reads: no order is changed, cancelled or moved.
 * <ul>
 * <li>CANCEL: the requirement is already covered by stock or earlier supply, so this supply is not needed (only supply on which nothing has been booked);</li>
 * <li>RESCHEDULE_IN: the supply arrives later than it is needed (proposed date = the need date);</li>
 * <li>RESCHEDULE_OUT: the supply arrives earlier than it is needed.</li>
 * </ul>
 * The requirement date is the earliest date at which the product is needed in the plant; later requirements of the same product are not separated (documented limit).
 */
final class MrpExceptions {
    private MrpExceptions() {}

    static final String CANCEL = "CANCEL", IN = "RESCHEDULE_IN", OUT = "RESCHEDULE_OUT";

    /** @param started something was already booked on it (goods, activity, receipt): it can be rescheduled but never recommended for cancellation. */
    record SupplyDoc(String kind, String number, String material, long openMilli, LocalDate date, boolean started) {}

    /**
     * @param netBeforeSupply per product: requirement + safety stock - stock (positive = supply is needed); the function is asked for products the run did not plan
     * @param need earliest requirement date per product (missing = today)
     */
    static List<Map<String, Object>> analyze(List<SupplyDoc> supply, Function<String, Long> netBeforeSupply, Map<String, LocalDate> need, long toleranceDays, LocalDate today) {
        Map<String, List<SupplyDoc>> by = new LinkedHashMap<>();
        for (SupplyDoc s : supply) if (s.openMilli() > 0 && s.date() != null) by.computeIfAbsent(s.material(), k -> new ArrayList<>()).add(s);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<SupplyDoc>> e : by.entrySet()) {
            String material = e.getKey();
            List<SupplyDoc> docs = new ArrayList<>(e.getValue());
            docs.sort(Comparator.comparing(SupplyDoc::date).thenComparing(SupplyDoc::number));
            long remaining = netBeforeSupply.apply(material);
            LocalDate needed = need.getOrDefault(material, today);
            for (SupplyDoc s : docs) {
                if (remaining <= 0) {
                    if (!s.started()) out.add(row(CANCEL, s, needed, null, "Not needed: the requirement of " + material + " is covered by stock and earlier supply. Consider cancelling " + s.kind() + " " + s.number() + "."));
                    continue;
                }
                remaining -= s.openMilli();
                long off = ChronoUnit.DAYS.between(needed, s.date());
                if (off > toleranceDays) out.add(row(IN, s, needed, needed, s.kind() + " " + s.number() + " arrives " + off + " day(s) after " + material + " is needed (" + needed + "). Consider bringing it forward to " + needed + "."));
                else if (-off > toleranceDays) out.add(row(OUT, s, needed, needed, s.kind() + " " + s.number() + " arrives " + (-off) + " day(s) before " + material + " is needed (" + needed + "). Consider pushing it out to " + needed + "."));
            }
        }
        return out;
    }

    private static Map<String, Object> row(String type, SupplyDoc s, LocalDate needed, LocalDate proposed, String message) {
        Map<String, Object> r = Data.mapOf("type", type, "supplyKind", s.kind(), "supplyNumber", s.number(), "material", s.material(), "openQtyMilli", s.openMilli(), "supplyDate", s.date().toString(), "needDate", needed.toString(), "started", s.started(), "message", message);
        if (proposed != null) r.put("proposedDate", proposed.toString());
        return r;
    }
}
