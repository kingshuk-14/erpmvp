package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Weekly report of unmapped service spend (A-764, CA 2026-12-08): the posted service receipts whose purchase order line has no service type. They are not defaulted to professional fees; they post
 * to the SERVICE_SUSPENSE key so the spend is visible. Read only, nothing is posted or changed. The accountant sets the service type on future orders and reclassifies the suspense balance in Finance.
 */
@Service
public class ServiceSuspenseReport {
    private final RecordStores stores;

    public ServiceSuspenseReport(RecordStores stores) { this.stores = stores; }

    @SuppressWarnings("unchecked")
    public Map<String, Object> report(String company, LocalDate from, LocalDate to, Principal by) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (from == null || to == null) throw new PlatformException.Invalid("Give the period: from and to, for example 2026-11-01 and 2026-11-30.");
        if (from.isAfter(to)) throw new PlatformException.Invalid("The period starts after it ends.");
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        List<Object> rows = new ArrayList<>();
        Map<String, long[]> weeks = new LinkedHashMap<>();   // ISO week -> {count, value}
        long total = 0;
        List<Doc> grs = new ArrayList<>(stores.of("mm").list(RecordStore.Query.of(MmDocTypes.GR).company(company).status("POSTED").limit(500_000)));
        grs.sort(java.util.Comparator.comparing((Doc g) -> g.docDate() != null ? g.docDate() : LocalDate.parse(Data.str(g.data(), "docDate"))).thenComparing(Doc::number));
        for (Doc g : grs) {
            LocalDate d = g.docDate() != null ? g.docDate() : LocalDate.parse(Data.str(g.data(), "docDate"));
            if (d.isBefore(from) || d.isAfter(to)) continue;
            for (Map<String, Object> l : Data.lines(g.data())) {
                if (!ServiceAccrual.SERVICE.equals(Data.str(l, "lineKind"))) continue;
                String t = Data.str(l, "serviceType");
                if (t != null && !t.isBlank()) continue;
                long value = Data.lng(l, "orderValue");
                String week = d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + String.format("%02d", d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
                long[] w = weeks.computeIfAbsent(week, k -> new long[2]);
                w[0]++; w[1] += value; total += value;
                rows.add(Data.mapOf("week", week, "receipt", g.number(), "date", d.toString(), "po", Data.str(g.data(), "po"), "poLine", Data.lng(l, "poLine"), "costObjectType", Data.str(l, "costObjectType") == null ? "" : Data.str(l, "costObjectType"),
                        "costObject", Data.str(l, "costObject") == null ? "" : Data.str(l, "costObject"), "value", value, "currency", g.currency() == null ? "" : g.currency(), "journal", Data.str(g.data(), "fiNumberSuspense") == null ? "" : Data.str(g.data(), "fiNumberSuspense")));
            }
        }
        List<Object> byWeek = new ArrayList<>();
        weeks.forEach((k, v) -> byWeek.add(Data.mapOf("week", k, "lines", v[0], "value", v[1])));
        return Data.mapOf("company", company, "from", from.toString(), "to", to.toString(), "rows", rows, "byWeek", byWeek, "lines", rows.size(), "totalValue", total, "accountKey", "SERVICE_SUSPENSE",
                "note", "Service receipts without a service type. They were posted to the SERVICE_SUSPENSE key (no default account) instead of professional fees, so that unmapped spend is visible. Give future order lines a service type and reclassify the suspense balance in Finance. Read only.");
    }
}
