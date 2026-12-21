package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cost sheet of one production order, read only (wave 9b): planned against actual quantities and minutes, the value booked so far, work in progress, the cost that scrap carries
 * (an ESTIMATE spread pro rata over everything produced, labelled as such: no scrap posting exists, scrap cost stays in the order's work in progress and is spread over the good
 * receipts, see A-902) and plain consistency findings between components, confirmations and receipts. It computes from the order document only; it posts and changes nothing.
 */
public final class OrderCostSheet {
    private OrderCostSheet() {}

    private static long pct(long a, long b) { return b == 0 ? 0 : BigDecimal.valueOf(a).multiply(BigDecimal.valueOf(10_000)).divide(BigDecimal.valueOf(b), 0, RoundingMode.HALF_UP).longValue(); }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> of(Doc o) {
        Map<String, Object> d = o.data();
        long qty = Data.lng(d, "qtyMilli"), got = Data.lng(d, "receivedMilli"), scrap = Data.lng(d, "scrapMilli"), rework = Data.lng(d, "reworkMilli");
        long net = qty - scrap - rework;
        List<String> findings = new ArrayList<>();
        List<Object> comps = new ArrayList<>();
        long issuedValue = 0, issuedQtyTotal = 0;
        for (Map<String, Object> l : Data.lines(d)) {
            long planned = Data.lng(l, "qtyMilli"), issued = Data.lng(l, "issuedMilli"), value = Data.lng(l, "issuedValue");
            issuedValue += value; issuedQtyTotal += issued;
            comps.add(Data.mapOf("component", Data.str(l, "component"), "plannedMilli", planned, "issuedMilli", issued, "varianceMilli", issued - planned, "issuedValue", value, "unitValue", issued == 0 ? null : BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(issued), 0, RoundingMode.HALF_UP).longValue(), "unplanned", Boolean.TRUE.equals(l.get("unplanned"))));
            if (issued > planned && planned > 0) findings.add("Component " + Data.str(l, "component") + ": issued more than planned (over-consumption).");
            if (net > 0 && got > 0 && planned > 0 && issued < BigDecimal.valueOf(planned).multiply(BigDecimal.valueOf(Math.min(got, net))).divide(BigDecimal.valueOf(net), 0, RoundingMode.DOWN).longValue())
                findings.add("Component " + Data.str(l, "component") + ": less issued than the quantity received needs (issue it, or switch on pp.backflush.enabled).");
        }
        List<Object> ops = new ArrayList<>();
        long activity = 0, reversed = 0, produced = 0, opScrap = 0;
        if (d.get("operations") instanceof List<?> ol) for (Object x : ol) {
            Map<String, Object> op = (Map<String, Object>) x;
            long rev = 0;
            if (op.get("log") instanceof List<?> log) for (Object e : log) if (e instanceof Map<?, ?> em && Boolean.TRUE.equals(em.get("reversed"))) rev++;
            reversed += rev; activity += Data.lng(op, "activityValue"); produced += Data.lng(op, "producedMilli"); opScrap += Data.lng(op, "scrapConfirmedMilli");
            ops.add(Data.mapOf("no", Data.lng(op, "no"), "description", Data.str(op, "description"), "workCentre", Data.str(op, "workCentre"), "plannedMinutesMilli", Data.lng(op, "plannedMinutesMilli"), "confirmedMinutesMilli", Data.lng(op, "confirmedMinutesMilli"),
                    "varianceMinutesMilli", Data.lng(op, "confirmedMinutesMilli") - Data.lng(op, "plannedMinutesMilli"), "activityValue", Data.lng(op, "activityValue"), "producedMilli", Data.lng(op, "producedMilli"), "scrapMilli", Data.lng(op, "scrapConfirmedMilli"), "reversedConfirmations", rev));
        }
        long cost = issuedValue + activity, received = Data.lng(d, "receivedValue"), wip = cost - received;
        if (got > 0 && issuedQtyTotal == 0 && !Data.lines(d).isEmpty()) findings.add("Finished goods were received but no component was issued.");
        if (got > 0 && received > cost && !"SETTLED".equals(o.status()) && !"CLOSED".equals(o.status())) findings.add("The goods received carry more value than the order has cost so far (standard price above actual): the difference is cleared as variance at settlement.");
        if (got >= net && net > 0 && wip != 0 && !"SETTLED".equals(o.status()) && !"CLOSED".equals(o.status())) findings.add("Everything was received; the remaining work in progress " + wip + " is cleared by settlement.");
        long basis = got + scrap + rework;
        Long scrapCost = basis > 0 && scrap > 0 ? BigDecimal.valueOf(cost).multiply(BigDecimal.valueOf(scrap)).divide(BigDecimal.valueOf(basis), 0, RoundingMode.HALF_UP).longValue() : null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("order", o.number()); out.put("status", o.status()); out.put("material", Data.str(d, "material")); out.put("currency", o.currency());
        out.put("qtyMilli", qty); out.put("receivedMilli", got); out.put("scrapMilli", scrap); out.put("reworkMilli", rework); out.put("operationScrapMilli", opScrap);
        out.put("components", comps); out.put("operations", ops);
        out.put("materialValue", issuedValue); out.put("activityValue", activity); out.put("costToDate", cost); out.put("receivedValue", received); out.put("wipValue", wip);
        out.put("scrapCostEstimate", scrapCost); out.put("scrapCostBasis", scrapCost == null ? null : "ESTIMATE_PRO_RATA_OF_COST_TO_DATE");
        out.put("scrapShareBp", basis == 0 ? 0 : pct(scrap, basis)); out.put("reversedConfirmations", reversed);
        if (Data.str(d, "settlement") != null) { out.put("settlement", Data.str(d, "settlement")); out.put("materialVariance", Data.lng(d, "materialVariance")); out.put("activityVariance", Data.lng(d, "activityVariance")); out.put("hadStandard", Boolean.TRUE.equals(d.get("hadStandard"))); }
        out.put("findings", findings);
        return out;
    }
}
