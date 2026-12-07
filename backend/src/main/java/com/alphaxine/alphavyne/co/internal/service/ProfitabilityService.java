package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.co.api.ProfitabilitySource.Fact;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/**
 * Profitability analysis (CO-004): contribution margin = revenue - cost of goods sold - project cost, by product, customer, channel or project, optionally as a matrix of two dimensions
 * (the heat-map of CO-008). Facts come from the {@link ProfitabilitySource}s of the sales and project modules. Nothing is converted between currencies: every result is per currency.
 */
@Service
public class ProfitabilityService {
    static final Map<String, Function<Fact, String>> DIMS = Map.of("product", Fact::product, "customer", Fact::customer, "channel", Fact::channel, "project", Fact::project);
    private final List<ProfitabilitySource> sources;

    public ProfitabilityService(List<ProfitabilitySource> sources) { this.sources = sources; }

    private static Function<Fact, String> dim(String name) {
        Function<Fact, String> f = name == null ? null : DIMS.get(name);
        if (f == null) throw new PlatformException.Invalid("Analyse by product, customer, channel or project.");
        return f;
    }

    private static String label(String v) { return v == null || v.isBlank() ? "(none)" : v; }

    private static final class Cell {
        long revenue, cogs, projectCost;
        void add(Fact f) {
            switch (f.kind()) { case REVENUE -> revenue += f.amount(); case COGS -> cogs += f.amount(); case PROJECT_COST -> projectCost += f.amount(); }
        }
        long margin() { return revenue - cogs - projectCost; }
        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("revenue", revenue); m.put("cogs", cogs); m.put("projectCost", projectCost); m.put("margin", margin());
            m.put("marginBp", revenue > 0 ? Math.round(margin() * 10000.0 / revenue) : null);
            return m;
        }
    }

    public Map<String, Object> analyse(String company, LocalDate from, LocalDate to, String by, String then) {
        Function<Fact, String> rowDim = dim(by), colDim = then == null || then.isBlank() ? null : dim(then);
        if (colDim != null && by.equals(then)) throw new PlatformException.Invalid("Choose two different dimensions.");
        Map<String, Cell> rows = new TreeMap<>(), cells = new TreeMap<>(), totals = new TreeMap<>();
        for (ProfitabilitySource s : sources) for (Fact f : s.facts(company, from, to)) {
            String cur = f.currency(), r = label(rowDim.apply(f));
            rows.computeIfAbsent(cur + "\u0000" + r, k -> new Cell()).add(f);
            totals.computeIfAbsent(cur, k -> new Cell()).add(f);
            if (colDim != null) cells.computeIfAbsent(cur + "\u0000" + r + "\u0000" + label(colDim.apply(f)), k -> new Cell()).add(f);
        }
        List<Map<String, Object>> rowOut = new ArrayList<>(), cellOut = new ArrayList<>(), totalOut = new ArrayList<>();
        rows.forEach((k, c) -> { String[] p = k.split("\u0000", 2); Map<String, Object> m = new LinkedHashMap<>(); m.put("currency", p[0]); m.put("key", p[1]); m.putAll(c.toMap()); rowOut.add(m); });
        rowOut.sort(Comparator.comparing((Map<String, Object> m) -> (String) m.get("currency")).thenComparing((Map<String, Object> m) -> -(Long) m.get("margin")));
        cells.forEach((k, c) -> { String[] p = k.split("\u0000", 3); Map<String, Object> m = new LinkedHashMap<>(); m.put("currency", p[0]); m.put("row", p[1]); m.put("col", p[2]); m.putAll(c.toMap()); cellOut.add(m); });
        totals.forEach((k, c) -> { Map<String, Object> m = new LinkedHashMap<>(); m.put("currency", k); m.putAll(c.toMap()); totalOut.add(m); });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("company", company); out.put("by", by); out.put("then", colDim == null ? null : then); out.put("from", from == null ? null : from.toString()); out.put("to", to == null ? null : to.toString());
        out.put("rows", rowOut); out.put("totals", totalOut);
        if (colDim != null) out.put("cells", cellOut);
        out.put("assumption", "Contribution margin = revenue - cost of goods sold - project cost. Revenue is the net amount of posted billing documents and project invoices less credit memos; cost of goods is the cost value stamped on the delivery at goods issue, pro rata to the quantity billed (a credit memo credits back the cost of the returned quantity); project cost is posted project cost bookings, shown under the product (project work) and the channel PROJECT. Overheads, allocations and stock revaluation are not included. Amounts are per currency, nothing is converted.");
        return out;
    }
}
