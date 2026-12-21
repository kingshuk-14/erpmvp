package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * CO-053 profitability planning: the revenue and margin targets of a year (reference kind CO_PA_TARGET) against the profitability actuals up to a date. Each target names a customer, product, channel or project; the
 * report shows the planned revenue, the actual revenue, the target margin and the actual margin in basis points, and whether the margin is below the target. Targets in a currency other than the actual's are shown
 * without a comparison (nothing is converted). Read only.
 */
@Service
public class CoPaTargetService {
    private final RecordStores stores;
    private final ProfitabilityService profitability;

    public CoPaTargetService(RecordStores stores, ProfitabilityService profitability) { this.stores = stores; this.profitability = profitability; }

    @SuppressWarnings("unchecked")
    public Map<String, Object> report(String company, int year, LocalDate asOf) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        LocalDate from = LocalDate.of(year, 1, 1), to = asOf == null || asOf.getYear() != year ? LocalDate.of(year, 12, 31) : asOf;
        List<Doc> targets = new ArrayList<>();
        for (Doc t : stores.of("co").list(RecordStore.Query.of("ref." + CoW1.PA_TARGET).status("ACTIVE").limit(10000)))
            if (company.equals(Data.str(t.data(), "companyCode")) && year == Data.lng(t.data(), "year")) targets.add(t);
        Map<String, Map<String, Map<String, Object>>> actual = new LinkedHashMap<>();   // dimension -> currency|key -> row
        List<Map<String, Object>> rows = new ArrayList<>();
        long below = 0;
        for (Doc t : targets) {
            String by = Data.str(t.data(), "by"), key = Data.str(t.data(), "key"), cur = Data.str(t.data(), "currency");
            Map<String, Map<String, Object>> byKey = actual.computeIfAbsent(by, d -> {
                Map<String, Map<String, Object>> m = new LinkedHashMap<>();
                for (Map<String, Object> r : (List<Map<String, Object>>) profitability.analyse(company, from, to, d, null).get("rows")) m.put(r.get("currency") + "|" + r.get("key"), r);
                return m;
            });
            Map<String, Object> a = byKey.get(cur + "|" + key);
            long rev = a == null ? 0 : Data.lng(a, "revenue"), plan = Data.lng(t.data(), "revenue"), targetBp = Data.lng(t.data(), "marginBp");
            Long actualBp = a == null || a.get("marginBp") == null ? null : ((Number) a.get("marginBp")).longValue();
            boolean low = actualBp != null && actualBp < targetBp;
            if (low) below++;
            rows.add(Data.mapOf("target", t.number(), "by", by, "key", key, "currency", cur, "plannedRevenue", plan, "actualRevenue", rev, "revenueVariance", rev - plan, "targetMarginBp", targetBp, "actualMarginBp", actualBp, "marginBelowTarget", low));
        }
        return Data.mapOf("companyCode", company, "year", (long) year, "from", from.toString(), "to", to.toString(), "rows", rows, "targets", (long) rows.size(), "belowTarget", below,
                "note", "Actuals are the profitability analysis of the period (contribution margin = revenue less cost of goods, project cost and labour); a target with no actual shows zero revenue and no margin.");
    }
}
