package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.sd.api.QuoteCostingProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The deterministic baseline: unit cost is the quantity-weighted average cost of past sales of the material; the target margin is the average margin the same customer paid
 * (at least two sales) else the average margin of all past sales; the suggested price is cost / (1 - margin), never below cost plus the configured minimum margin. The range is
 * the 25th to 75th percentile of past margins. It is statistics over history, not a trained model, and says so in its notes.
 */
@Component
public class StatisticalCosting implements QuoteCostingProvider {
    @Override public String id() { return "STATISTICAL"; }

    private static long margin(Sale s) { return s.unitPrice() <= 0 ? 0 : (s.unitPrice() - s.unitCost()) * 10_000 / s.unitPrice(); }

    private static long priceFor(long cost, long marginBp) { return marginBp >= 9_900 ? cost * 100 : Math.round(cost * 10_000.0 / (10_000 - marginBp)); }

    @Override
    public Suggestion suggest(Request r, List<Sale> history) {
        List<Sale> all = history.stream().filter(s -> s.qtyMilli() > 0 && s.unitCost() > 0).toList();
        if (all.isEmpty()) return new Suggestion(id(), "NO_HISTORY", 0, 0, 0, 0, 0, "none", "NONE", 0, List.of("No delivered sale of this material with a cost of goods is on record: price it from the conditions or by hand."));
        long wq = 0, wc = 0;
        for (Sale s : all) { wq += s.qtyMilli(); wc += s.unitCost() * s.qtyMilli(); }
        boolean byGrade = r.gradeUnitCost() > 0;
        long cost = byGrade ? r.gradeUnitCost() : Math.round((double) wc / wq);
        List<Sale> mine = r.customer() == null ? List.of() : all.stream().filter(s -> r.customer().equals(s.customer())).toList();
        boolean own = mine.size() >= 2;
        List<Sale> basis = own ? mine : all;
        long avg = Math.round(basis.stream().mapToLong(StatisticalCosting::margin).average().orElse(0));
        List<Long> sorted = new ArrayList<>(all.stream().map(StatisticalCosting::margin).sorted(Comparator.naturalOrder()).toList());
        long p25 = sorted.get((int) Math.floor((sorted.size() - 1) * 0.25)), p75 = sorted.get((int) Math.ceil((sorted.size() - 1) * 0.75));
        long floor = Math.max(r.minMarginBp(), 0);
        List<String> notes = new ArrayList<>();
        long target = avg;
        if (target < floor) { target = floor; notes.add("The historical margin is below the configured minimum; the minimum margin is applied."); }
        long price = priceFor(cost, target), low = priceFor(cost, Math.max(p25, floor)), high = priceFor(cost, Math.max(p75, floor));
        notes.add((own ? "Margin of this customer's " + mine.size() + " past sales" : "Margin of all " + all.size() + " past sales") + " averages " + avg / 100.0 + "%.");
        if (byGrade) notes.add("Unit cost is the cost rate per hour of grade " + r.grade() + " today; the margin history compares each past sale of the item with the grade cost rate of its own day (quantity read as hours). Statistics over history, not a trained model; review before quoting.");
        else notes.add("Unit cost is the quantity-weighted average cost of goods of past deliveries. Statistics over history, not a trained model; review before quoting.");
        String conf = all.size() >= 10 ? "HIGH" : all.size() >= 3 ? "MEDIUM" : "LOW";
        return new Suggestion(id(), "OK", price, low, high, cost, price <= 0 ? 0 : (price - cost) * 10_000 / price, own ? "CUSTOMER_HISTORY" : "ALL_HISTORY", conf, all.size(), notes);
    }
}
