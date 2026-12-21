package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Sales reports (SD-080), read-only: the order backlog (what is ordered and not yet billed, by line), the billing list and sales by customer, by material or by month from posted billing documents.
 * Amounts are in minor units of the company currency; a document in another currency is listed in its own currency and left out of the totals (nothing is converted behind the user's back).
 */
public class SdReportsService {
    private final RecordStores stores;

    public SdReportsService(RecordStores stores) { this.stores = stores; }

    public Map<String, Object> backlog(String company, String customer, String localCurrency) {
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0;
        for (Doc o : stores.of("sd").list(RecordStore.Query.of(SdDocTypes.ORDER).company(company).limit(100_000))) {
            if (!List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED").contains(o.status())) continue;
            if (customer != null && !customer.equals(Data.str(o.data(), "customer"))) continue;
            for (Map<String, Object> l : Data.lines(o.data())) {
                long open = Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "billedMilli"));
                if (open == 0) continue;
                long value = Qty.value(open, Data.lng(l, "unitPrice")), toDeliver = Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "deliveredMilli"));
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("order", o.number()); r.put("line", Data.lng(l, "lineNo")); r.put("customer", Data.str(o.data(), "customer")); r.put("material", Data.str(l, "material")); r.put("requestedDate", Data.str(o.data(), "requestedDate"));
                r.put("toDeliverMilli", toDeliver); r.put("toBillMilli", open); r.put("openValue", value); r.put("currency", o.currency());
                rows.add(r);
                if (localCurrency != null && localCurrency.equals(o.currency())) total += value;
            }
        }
        rows.sort(Comparator.<Map<String, Object>, String>comparing(r -> String.valueOf(r.get("requestedDate"))).thenComparing(r -> (String) r.get("order")));
        return Data.mapOf("rows", rows, "totalOpenValue", total);
    }

    /** Posted billing documents (not cancelled) in a date range. */
    public List<Map<String, Object>> billingList(String company, LocalDate from, LocalDate to) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc b : stores.of("sd").list(RecordStore.Query.of(SdDocTypes.BILLING).company(company).status("POSTED").limit(100_000))) {
            if (b.docDate() == null || (from != null && b.docDate().isBefore(from)) || (to != null && b.docDate().isAfter(to))) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("billing", b.number()); r.put("date", b.docDate().toString()); r.put("customer", b.partnerId()); r.put("salesOrder", Data.str(b.data(), "salesOrder")); r.put("amount", b.amount()); r.put("currency", b.currency());
            rows.add(r);
        }
        rows.sort(Comparator.<Map<String, Object>, String>comparing(r -> (String) r.get("date")).thenComparing(r -> (String) r.get("billing")));
        return rows;
    }

    /** Net sales from posted billing lines grouped by CUSTOMER, MATERIAL or MONTH. */
    public Map<String, Object> sales(String company, String by, LocalDate from, LocalDate to, String localCurrency) {
        if (!List.of("CUSTOMER", "MATERIAL", "MONTH").contains(by)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Group by CUSTOMER, MATERIAL or MONTH.");
        Map<String, long[]> groups = new TreeMap<>();
        long skipped = 0;
        for (Doc b : stores.of("sd").list(RecordStore.Query.of(SdDocTypes.BILLING).company(company).status("POSTED").limit(100_000))) {
            if (b.docDate() == null || (from != null && b.docDate().isBefore(from)) || (to != null && b.docDate().isAfter(to))) continue;
            if (localCurrency != null && !localCurrency.equals(b.currency())) { skipped++; continue; }
            for (Map<String, Object> l : Data.lines(b.data())) {
                String key = "CUSTOMER".equals(by) ? String.valueOf(b.partnerId()) : "MATERIAL".equals(by) ? String.valueOf(Data.str(l, "material")) : b.docDate().toString().substring(0, 7);
                long[] g = groups.computeIfAbsent(key, k -> new long[2]);
                g[0] += Data.lng(l, "netAmount"); g[1] += Data.lng(l, "qtyMilli");
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0;
        for (var e : groups.entrySet()) { rows.add(Data.mapOf("key", e.getKey(), "netSales", e.getValue()[0], "qtyMilli", e.getValue()[1])); total += e.getValue()[0]; }
        if (!"MONTH".equals(by)) rows.sort(Comparator.<Map<String, Object>, Long>comparing(r -> (Long) r.get("netSales")).reversed());
        return Data.mapOf("by", by, "rows", rows, "total", total, "otherCurrencyDocuments", skipped);
    }
}
