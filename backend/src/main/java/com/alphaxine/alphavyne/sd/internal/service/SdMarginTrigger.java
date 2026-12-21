package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.sd.api.QuoteCostingProvider;
import com.alphaxine.alphavyne.sd.api.SdApprovalTrigger;
import com.alphaxine.alphavyne.sd.api.SdB1;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Margin approval (SD-040, the trigger that A1 left as an interface only). A line whose margin falls below {@code sd.margin.min_bp} sends the quotation or order through approval. The cost of a goods line is
 * the quantity-weighted average cost of past posted deliveries of the material; of an hourly line (a grade) the cost rate of the grade on the document date. A cost that is not known (no history, no rate,
 * a document in a foreign currency) needs approval too unless {@code sd.margin.unknown_cost_ok} is set (fail closed). Off unless {@code sd.margin.approval_enabled}; it only reports, it changes nothing.
 */
@Component
public class SdMarginTrigger implements SdApprovalTrigger {
    private final ConfigApi config;
    private final QuoteCostingService costing;
    private final CostRateApi rates;
    private final OrgDirectory org;
    private final Clock clock;

    public SdMarginTrigger(ConfigApi config, QuoteCostingService costing, CostRateApi rates, OrgDirectory org, Clock clock) { this.config = config; this.costing = costing; this.rates = rates; this.org = org; this.clock = clock; }

    @Override
    public List<String> reasons(String kind, String action, Doc d) {
        String co = d.companyCode();
        if (!config.bool(SdB1.CFG_MARGIN_APPROVAL, co)) return List.of();
        long min = config.number(SdB1.CFG_MARGIN_MIN_BP, co);
        if (min <= 0) return List.of();
        boolean unknownOk = config.bool(SdB1.CFG_MARGIN_UNKNOWN_OK, co);
        String local = org.companyCurrency(co).orElse(null);
        boolean sameCurrency = local != null && local.equals(d.currency());
        LocalDate on = d.docDate() != null ? d.docDate() : LocalDate.now(clock);
        List<String> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            if (l.get("unitPrice") == null) continue;
            long no = Data.lng(l, "lineNo"), price = Data.lng(l, "unitPrice");
            String mat = Data.str(l, "material"), grade = Data.str(l, "grade");
            Long cost = sameCurrency && mat != null ? unitCost(mat, grade, co, on) : null;
            if (cost == null) { if (!unknownOk) out.add("Line " + no + ": the cost of " + mat + " is not known, so its margin cannot be checked."); continue; }
            if (price <= 0) { out.add("Line " + no + ": the price is not above zero (cost " + cost + ")."); continue; }
            long bp = (price - cost) * 10_000 / price;
            if (bp < min) out.add("Line " + no + ": margin " + bp + " bp (price " + price + ", cost " + cost + ") is below the minimum of " + min + " bp.");
        }
        return out;
    }

    /** Cost per unit in minor units of the company currency; null when it is not known. */
    Long unitCost(String material, String grade, String company, LocalDate on) {
        if (grade != null && !grade.isBlank()) return rates.rate(company, grade, on).map(CostRateApi.Rate::costPerHourMinor).orElse(null);
        long qty = 0, value = 0;
        for (QuoteCostingProvider.Sale s : costing.history(material)) { qty += s.qtyMilli(); value += Math.multiplyExact(s.unitCost(), s.qtyMilli()); }
        return qty > 0 ? Math.round(value / (double) qty) : null;
    }
}
