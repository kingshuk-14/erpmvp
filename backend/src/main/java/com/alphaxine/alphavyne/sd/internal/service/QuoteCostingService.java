package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.sd.api.QuoteCostingProvider;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** AI-assisted quote and bid costing (SD-010): gathers the history of posted deliveries (price and cost of goods) and asks the configured provider (config sd.costing.provider, default STATISTICAL). Read-only advice. */
@Service
public class QuoteCostingService {
    public static final String PROVIDER = "sd.costing.provider", MIN_MARGIN = "sd.costing.min_margin_bp";
    private final RecordStores stores;
    private final ConfigApi config;
    private final List<QuoteCostingProvider> providers;
    private final CostRateApi rates;
    private final java.time.Clock clock;

    public QuoteCostingService(RecordStores stores, ConfigApi config, List<QuoteCostingProvider> providers, CostRateApi rates, java.time.Clock clock) {
        this.stores = stores;
        this.config = config;
        this.providers = providers;
        this.rates = rates;
        this.clock = clock;
    }

    /**
     * Past sales of a labour item for a grade (WP-04): the posted billing lines of the material, quantity read as hours, each with the grade cost rate of its billing day as the unit cost. Lines of days
     * the grade has no rate are left out (and counted by the caller); nothing is costed at zero.
     */
    public List<QuoteCostingProvider.Sale> gradeHistory(String material, String grade, String company, int[] unrated) {
        List<QuoteCostingProvider.Sale> out = new ArrayList<>();
        for (Doc b : stores.of("sd").list(RecordStore.Query.of(SdDocTypes.BILLING).company(company).status("POSTED").limit(100_000))) {
            if (b.docDate() == null) continue;
            for (Map<String, Object> l : Data.lines(b.data())) {
                if (!material.equals(Data.str(l, "material"))) continue;
                long q = Data.lng(l, "qtyMilli");
                if (q <= 0) continue;
                CostRateApi.Rate r = rates.rate(company, grade, b.docDate()).orElse(null);
                if (r == null) { unrated[0]++; continue; }
                out.add(new QuoteCostingProvider.Sale(b.partnerId(), Data.str(b.data(), "salesOrder"), q, Math.round(Data.lng(l, "netAmount") * 1000.0 / q), r.costPerHourMinor()));
            }
        }
        return out;
    }

    public List<QuoteCostingProvider.Sale> history(String material) {
        List<QuoteCostingProvider.Sale> out = new ArrayList<>();
        for (Doc d : stores.of("sd").list(RecordStore.Query.of(SdDocTypes.DELIVERY).status("POSTED").limit(100_000))) {
            for (Map<String, Object> l : Data.lines(d.data())) {
                if (!material.equals(Data.str(l, "material"))) continue;
                long q = Data.lng(l, "qtyMilli");
                if (q <= 0) continue;
                out.add(new QuoteCostingProvider.Sale(d.partnerId(), Data.str(d.data(), "salesOrder"), q, Data.lng(l, "unitPrice"), Math.round(Data.lng(l, "costValue") * 1000.0 / q)));
            }
        }
        return out;
    }

    public Map<String, Object> suggest(String material, String customer, Object qty, String currency) { return suggest(material, customer, qty, currency, null, null); }

    /** @param grade blank for a goods line; with a grade the cost is the cost rate of that grade (needs co.margin.basis = HOURS and a rate valid today for the company). */
    public Map<String, Object> suggest(String material, String customer, Object qty, String currency, String grade, String company) {
        if (material == null || material.isBlank()) throw new PlatformException.Invalid("Give the material.");
        String g = grade == null || grade.isBlank() ? null : grade.trim();
        CostRateApi.Rate rate = null;
        int[] unrated = {0};
        if (g != null) {
            if (!CostRateApi.hoursBasis(config)) throw new PlatformException.Invalid("Costing by grade needs the margin basis HOURS (configuration " + CostRateApi.MARGIN_BASIS + " is GOODS).");
            rate = rates.rate(company, g, java.time.LocalDate.now(clock)).orElseThrow(() -> new PlatformException.Invalid("Grade " + g + " has no cost rate today" + (company == null ? "" : " for company " + company) + ": add one under Admin Console, Controlling, Cost rates. Nothing is guessed."));
            if (currency != null && !currency.isBlank() && !currency.equals(rate.currency())) throw new PlatformException.Invalid("The cost rate of grade " + g + " is in " + rate.currency() + ", the quotation is in " + currency + "; nothing is converted.");
        }
        String id = config.value(PROVIDER, null).map(String::valueOf).filter(s -> !s.isBlank()).orElse("STATISTICAL");
        QuoteCostingProvider p = providers.stream().filter(x -> x.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No costing provider '" + id + "' is installed (config " + PROVIDER + ")."));
        List<QuoteCostingProvider.Sale> h = g == null ? history(material) : gradeHistory(material, g, company, unrated);
        QuoteCostingProvider.Suggestion s = p.suggest(new QuoteCostingProvider.Request(material, customer == null || customer.isBlank() ? null : customer, qty == null ? 0 : Qty.milli(qty), currency, config.number(MIN_MARGIN, null), g, rate == null ? 0L : rate.costPerHourMinor()), h);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("material", material); out.put("customer", customer); out.put("provider", s.provider()); out.put("status", s.status()); out.put("suggestedUnitPrice", s.suggestedUnitPrice());
        out.put("lowUnitPrice", s.lowUnitPrice()); out.put("highUnitPrice", s.highUnitPrice()); out.put("unitCost", s.unitCost()); out.put("expectedMarginBp", s.expectedMarginBp()); out.put("basis", s.basis());
        out.put("confidence", s.confidence()); out.put("samples", s.samples()); out.put("notes", s.notes());
        out.put("costBasis", g == null ? "GOODS_COST" : "GRADE_COST_RATE"); out.put("grade", g); out.put("unratedSales", unrated[0]);
        out.put("quoteOutcomes", outcomes(material));
        out.put("volumeBands", volumeBands(h));
        out.put("history", h.stream().limit(20).map(x -> Data.mapOf("order", x.order(), "customer", x.customer(), "qtyMilli", x.qtyMilli(), "unitPrice", x.unitPrice(), "unitCost", x.unitCost())).toList());
        return out;
    }

    /** Win/loss of the company's own quotations that contained the material with a price: accepted or converted against rejected, with the average unit price of each group. Internal data only: there is no competitor data. */
    public Map<String, Object> outcomes(String material) {
        long won = 0, lost = 0, wonSum = 0, lostSum = 0;
        for (Doc q : stores.of("sd").list(RecordStore.Query.of(SdDocTypes.QUOTATION).limit(100_000))) {
            boolean isWon = "ACCEPTED".equals(q.status()) || "CONVERTED".equals(q.status()), isLost = "REJECTED".equals(q.status());
            if (!isWon && !isLost) continue;
            for (Map<String, Object> l : Data.lines(q.data())) {
                if (!material.equals(Data.str(l, "material")) || l.get("unitPrice") == null) continue;
                if (isWon) { won++; wonSum += Data.lng(l, "unitPrice"); } else { lost++; lostSum += Data.lng(l, "unitPrice"); }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("won", won); out.put("lost", lost);
        out.put("winRatePct", won + lost == 0 ? null : java.math.BigDecimal.valueOf(won * 100).divide(java.math.BigDecimal.valueOf(won + lost), 1, java.math.RoundingMode.HALF_UP).toPlainString());
        out.put("averageWonUnitPrice", won == 0 ? null : wonSum / won); out.put("averageLostUnitPrice", lost == 0 ? null : lostSum / lost);
        out.put("note", "Own quotations only (priced lines of accepted, converted and rejected quotations); there is no competitor or market data.");
        return out;
    }

    /** Average realised unit price of smaller and larger past sales, split at the median quantity (a rough volume effect; fewer than four sales are not split). */
    public Map<String, Object> volumeBands(List<QuoteCostingProvider.Sale> h) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (h.size() < 4) { out.put("status", "TOO_FEW_SALES"); out.put("samples", h.size()); return out; }
        List<Long> q = h.stream().map(QuoteCostingProvider.Sale::qtyMilli).sorted().toList();
        long median = q.get(q.size() / 2);
        long smallN = 0, smallSum = 0, largeN = 0, largeSum = 0;
        for (QuoteCostingProvider.Sale s : h) { if (s.qtyMilli() < median) { smallN++; smallSum += s.unitPrice(); } else { largeN++; largeSum += s.unitPrice(); } }
        out.put("status", smallN == 0 || largeN == 0 ? "NO_SPLIT" : "OK"); out.put("medianQtyMilli", median);
        out.put("belowMedianAverageUnitPrice", smallN == 0 ? null : smallSum / smallN); out.put("atOrAboveMedianAverageUnitPrice", largeN == 0 ? null : largeSum / largeN); out.put("samples", h.size());
        return out;
    }

    /** Writes the suggested unit price into one line of a DRAFT quotation (the user reviews and sends it as usual). Refused when there is no history; the line keeps a note of the basis. */
    public Doc applyToQuotation(String quotation, long lineNo, String actor) {
        com.alphaxine.alphavyne.platform.common.records.RecordStore store = stores.of("sd");
        Doc q = store.find(SdDocTypes.QUOTATION, quotation).orElseThrow(() -> new PlatformException.NotFound("Quotation " + quotation + " not found."));
        if (!"DRAFT".equals(q.status())) throw new PlatformException.Conflict("Quotation " + quotation + " is " + q.status() + "; only a draft can be priced.");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(q.data())) lines.add(new LinkedHashMap<>(l));
        if (lineNo < 1 || lineNo > lines.size()) throw new PlatformException.Invalid("Quotation " + quotation + " has no line " + lineNo + ".");
        Map<String, Object> line = lines.get((int) lineNo - 1);
        Map<String, Object> s = suggest(Data.str(line, "material"), q.partnerId(), line.get("qty"), q.currency(), Data.str(line, "grade"), q.companyCode());
        if (!"OK".equals(s.get("status"))) throw new PlatformException.Conflict("No suggestion for " + Data.str(line, "material") + ": " + s.get("status") + ".");
        line.put("unitPrice", s.get("suggestedUnitPrice"));
        line.put("costingNote", s.get("provider") + ", " + s.get("basis") + ", confidence " + s.get("confidence") + ", " + s.get("samples") + " sale(s); suggested by costing advice, reviewed by " + actor);
        Map<String, Object> data = new LinkedHashMap<>(q.data());
        data.put("lines", lines);
        Doc u = new Doc(q.id(), q.kind(), q.number(), q.companyCode(), q.status(), q.partnerId(), q.docDate(), q.currency(), q.amount(), data, q.createdBy(), q.createdAt(), actor, java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS), q.version());
        if (!store.update(u)) throw new PlatformException.Conflict("Quotation " + quotation + " was changed by someone else; reload and retry.");
        return store.find(SdDocTypes.QUOTATION, quotation).orElseThrow();
    }
}
