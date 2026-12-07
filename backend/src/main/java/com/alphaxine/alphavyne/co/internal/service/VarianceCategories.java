package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Splits the settlement variances of a production order into categories (CO-003), from the released standard (the estimate's component and operation lines) and what was actually issued and confirmed.
 * Material: for each component, quantity variance = (actual - standard quantity) x standard price and price variance = actual value - actual quantity x standard price; a component that is not
 * in the standard is all quantity variance, a standard component that was not issued is a negative quantity variance. Activity, per cost centre: efficiency (quantity) variance = (actual - standard minutes) x standard
 * rate per minute, rate variance = actual value - actual minutes x standard rate; the part of the efficiency variance caused by set-up time spread over a lot different from the costing lot size is reported as the
 * lot-size variance. Material value issued without a component (through Materials, MM-014) and what the standard contains for sub-assembly activity is shown apart, and the rounding difference is the residual,
 * so that the categories always add up to the total variance.
 */
final class VarianceCategories {
    private VarianceCategories() {}

    record Routing(String costCentre, long setupMinutesMilli) {}

    private static BigDecimal bd(long v) { return BigDecimal.valueOf(v); }

    private static long round(BigDecimal v) { return v.setScale(0, RoundingMode.HALF_UP).longValue(); }

    static Map<String, Object> analyse(List<Map<String, Object>> estimateLines, CostingApi.Settlement s, long materialVariance, long activityVariance, List<Routing> routing, long bomBaseMilli) {
        BigDecimal qty = bd(s.qtyMilli());
        // ---- material
        Map<String, long[]> actual = new TreeMap<>();   // qtyMilli, value
        for (CostingApi.ComponentActual c : s.components()) { long[] a = actual.computeIfAbsent(c.material(), k -> new long[2]); a[0] += c.qtyMilli(); a[1] += c.value(); }
        long attributed = actual.values().stream().mapToLong(a -> a[1]).sum();
        long price = 0, quantity = 0;
        List<Object> compRows = new java.util.ArrayList<>();
        java.util.Set<String> inStandard = new java.util.HashSet<>();
        for (Map<String, Object> l : estimateLines) {
            if (!"COMPONENT".equals(Data.str(l, "kind"))) continue;
            String m = Data.str(l, "item");
            inStandard.add(m);
            BigDecimal ratio = new BigDecimal(Data.str(l, "qtyPerUnit"));
            BigDecimal stdQty = ratio.multiply(qty);                                   // milli-units
            BigDecimal stdPrice = ratio.signum() == 0 ? BigDecimal.ZERO : bd(Data.lng(l, "materialCost")).divide(ratio, 10, RoundingMode.HALF_UP);   // minor units per unit
            long[] a = actual.getOrDefault(m, new long[2]);
            long q = round(bd(a[0]).subtract(stdQty).multiply(stdPrice).divide(bd(1000), 10, RoundingMode.HALF_UP));
            long p = a[1] - round(bd(a[0]).multiply(stdPrice).divide(bd(1000), 10, RoundingMode.HALF_UP));
            price += p; quantity += q;
            compRows.add(Data.mapOf("material", m, "standardQtyMilli", round(stdQty), "actualQtyMilli", a[0], "standardPrice", round(stdPrice), "actualValue", a[1], "quantityVariance", q, "priceVariance", p));
        }
        for (Map.Entry<String, long[]> e : actual.entrySet()) if (!inStandard.contains(e.getKey())) {
            quantity += e.getValue()[1];
            compRows.add(Data.mapOf("material", e.getKey(), "standardQtyMilli", 0L, "actualQtyMilli", e.getValue()[0], "standardPrice", 0L, "actualValue", e.getValue()[1], "quantityVariance", e.getValue()[1], "priceVariance", 0L, "unplanned", true));
        }
        long unattributed = s.actualMaterial() - attributed;
        long materialResidual = materialVariance - price - quantity - unattributed;
        // ---- activity
        Map<String, BigDecimal[]> std = new TreeMap<>();   // minutes, value
        for (Map<String, Object> l : estimateLines) {
            if (!"OPERATION".equals(Data.str(l, "kind"))) continue;
            BigDecimal[] a = std.computeIfAbsent(Data.str(l, "costCentre"), k -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
            a[0] = a[0].add(new BigDecimal(Data.str(l, "minutesPerUnit")).multiply(qty).divide(bd(1000), 10, RoundingMode.HALF_UP));
            a[1] = a[1].add(bd(Data.lng(l, "activityCost")).multiply(qty).divide(bd(1000), 10, RoundingMode.HALF_UP));
        }
        Map<String, long[]> act = new TreeMap<>();   // minutesMilli, value
        for (CostingApi.OperationActual o : s.operations()) { long[] a = act.computeIfAbsent(o.costCentre(), k -> new long[2]); a[0] += o.minutesMilli(); a[1] += o.value(); }
        long rate = 0, efficiency = 0, lot = 0;
        List<Object> ccRows = new java.util.ArrayList<>();
        java.util.Set<String> centres = new java.util.TreeSet<>(std.keySet()); centres.addAll(act.keySet());
        for (String cc : centres) {
            BigDecimal[] sd = std.getOrDefault(cc, new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
            long[] a = act.getOrDefault(cc, new long[2]);
            BigDecimal actMin = bd(a[0]).divide(bd(1000), 10, RoundingMode.HALF_UP);
            BigDecimal stdRate = sd[0].signum() == 0 ? BigDecimal.ZERO : sd[1].divide(sd[0], 10, RoundingMode.HALF_UP);   // minor units per minute
            long eff, rt;
            if (sd[0].signum() == 0) { eff = a[1]; rt = 0; }
            else { eff = round(actMin.subtract(sd[0]).multiply(stdRate)); rt = a[1] - round(actMin.multiply(stdRate)); }
            long ls = 0;
            if (sd[0].signum() != 0 && bomBaseMilli > 0 && s.qtyMilli() > 0) {
                BigDecimal setup = BigDecimal.ZERO;
                for (Routing r : routing) if (cc.equals(r.costCentre())) setup = setup.add(bd(r.setupMinutesMilli()).divide(bd(1000), 10, RoundingMode.HALF_UP));
                // set-up happens once per lot: it was costed spread over the costing lot (BOM base quantity) and is charged to the quantity produced
                ls = round(setup.multiply(BigDecimal.ONE.subtract(qty.divide(bd(bomBaseMilli), 10, RoundingMode.HALF_UP))).multiply(stdRate));
                if (a[0] == 0) ls = 0;
            }
            efficiency += eff - ls; lot += ls; rate += rt;
            ccRows.add(Data.mapOf("costCentre", cc, "standardMinutesMilli", round(sd[0].multiply(bd(1000))), "actualMinutesMilli", a[0], "standardValue", round(sd[1]), "actualValue", a[1], "efficiencyVariance", eff - ls, "rateVariance", rt, "lotSizeVariance", ls));
        }
        long activityResidual = activityVariance - rate - efficiency - lot;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("materialPrice", price); out.put("materialQuantity", quantity); out.put("materialUnattributed", unattributed); out.put("materialResidual", materialResidual);
        out.put("activityRate", rate); out.put("activityEfficiency", efficiency); out.put("activityLotSize", lot); out.put("activityResidual", activityResidual);
        out.put("components", compRows); out.put("costCentres", ccRows);
        return out;
    }
}
