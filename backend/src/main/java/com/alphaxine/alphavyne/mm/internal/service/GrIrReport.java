package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * The GR/IR balance at a period end (WP-05): what was received and not yet invoiced, per vendor and purchase order line, valued at the order price (the value the receipt posted to GR/IR and the
 * invoice clears), aged by the receipt date. Invoices are applied to the oldest receipts first. Receipts and invoices dated after the as-of date are ignored, reversed receipts and cancelled or blocked
 * invoices do not count. This is a REPORT: there is no automatic accrual reversal and nothing is posted; the balance is for the accountant to review.
 */
@Service
public class GrIrReport {
    public static final String[] BUCKETS = {"0-30", "31-60", "61-90", "over 90"};
    private final RecordStores stores;

    public GrIrReport(RecordStores stores) { this.stores = stores; }

    private record Tranche(LocalDate date, long qty) {}

    private static int bucket(long days) { return days <= 30 ? 0 : days <= 60 ? 1 : days <= 90 ? 2 : 3; }

    @SuppressWarnings("unchecked")
    public Map<String, Object> report(String company, LocalDate asOf, String vendor, String kind, Principal by) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (asOf == null) throw new PlatformException.Invalid("Give the as-of date, for example 2026-11-30.");
        if (kind != null && !kind.isBlank() && !ServiceAccrual.SERVICE.equals(kind) && !ServiceAccrual.GOODS.equals(kind)) throw new PlatformException.Invalid("The line kind filter is GOODS or SERVICE.");
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        RecordStore s = stores.of("mm");
        Map<String, List<Tranche>> received = new HashMap<>();          // po|line -> receipts in date order
        for (Doc g : s.list(RecordStore.Query.of(MmDocTypes.GR).company(company).status("POSTED").limit(500_000))) {
            LocalDate d = g.docDate() != null ? g.docDate() : LocalDate.parse(Data.str(g.data(), "docDate"));
            if (d.isAfter(asOf)) continue;
            for (Map<String, Object> l : Data.lines(g.data())) received.computeIfAbsent(Data.str(g.data(), "po") + "|" + Data.lng(l, "poLine"), k -> new ArrayList<>()).add(new Tranche(d, Qty.milli(l, "qty")));
        }
        Map<String, Long> invoiced = new HashMap<>();
        for (Doc iv : s.list(RecordStore.Query.of(MmDocTypes.IV).company(company).status("POSTED").limit(500_000))) {
            LocalDate d = iv.docDate() != null ? iv.docDate() : LocalDate.parse(Data.str(iv.data(), "docDate"));
            if (d.isAfter(asOf)) continue;
            for (Map<String, Object> l : Data.lines(iv.data())) invoiced.merge(Data.str(iv.data(), "po") + "|" + Data.lng(l, "poLine"), Qty.milli(l, "qty"), Long::sum);
        }
        List<Object> rows = new ArrayList<>();
        Map<String, long[]> perVendor = new LinkedHashMap<>();   // vendor -> {balance, b0..b3}
        long total = 0; long[] tb = new long[4]; long totalOver = 0;
        for (Doc po : s.list(RecordStore.Query.of(MmDocTypes.PO).company(company).limit(100_000))) {
            if (!List.of("RELEASED", "PARTIALLY_RECEIVED", "RECEIVED", "CLOSED").contains(po.status())) continue;
            String v = Data.str(po.data(), "vendor");
            if (vendor != null && !vendor.isBlank() && !vendor.equals(v)) continue;
            for (Map<String, Object> pl : Data.lines(po.data())) {
                String lineKind = ServiceAccrual.isService(pl) ? ServiceAccrual.SERVICE : ServiceAccrual.GOODS;
                if (kind != null && !kind.isBlank() && !kind.equals(lineKind)) continue;
                String key = po.number() + "|" + Data.lng(pl, "lineNo");
                List<Tranche> tr = received.getOrDefault(key, List.of());
                if (tr.isEmpty()) continue;
                List<Tranche> sorted = new ArrayList<>(tr); sorted.sort(java.util.Comparator.comparing(Tranche::date));
                long recQty = sorted.stream().mapToLong(Tranche::qty).sum(), invQty = invoiced.getOrDefault(key, 0L), price = Data.lng(pl, "unitPrice");
                Deque<long[]> open = new ArrayDeque<>();   // {epochDay, qty} oldest first
                long toClear = invQty;
                for (Tranche t : sorted) { long q = t.qty(); long used = Math.min(q, toClear); toClear -= used; if (q - used > 0) open.add(new long[] {t.date().toEpochDay(), q - used}); }
                if (toClear > 0) totalOver += Qty.value(toClear, price);   // invoiced more than received: cannot happen through the match, reported if data says so
                if (open.isEmpty()) continue;
                long[] bq = new long[4]; long openQty = 0; long oldest = open.peekFirst()[0];
                for (long[] o : open) { long days = ChronoUnit.DAYS.between(LocalDate.ofEpochDay(o[0]), asOf); bq[bucket(days)] += o[1]; openQty += o[1]; }
                long[] bv = new long[4]; long bal = 0;
                for (int i = 0; i < 4; i++) { bv[i] = Qty.value(bq[i], price); bal += bv[i]; }
                total += bal; for (int i = 0; i < 4; i++) tb[i] += bv[i];
                long[] pv = perVendor.computeIfAbsent(v, k -> new long[5]); pv[0] += bal; for (int i = 0; i < 4; i++) pv[i + 1] += bv[i];
                rows.add(Data.mapOf("vendor", v, "po", po.number(), "poLine", Data.lng(pl, "lineNo"), "material", Data.str(pl, "material"), "lineKind", lineKind, "costObject", Data.str(pl, "costObject") == null ? "" : Data.str(pl, "costObjectType") + " " + Data.str(pl, "costObject"),
                        "unitPrice", price, "receivedMilli", recQty, "invoicedMilli", invQty, "openMilli", openQty, "balance", bal, "oldestReceipt", LocalDate.ofEpochDay(oldest).toString(), "ageDays", ChronoUnit.DAYS.between(LocalDate.ofEpochDay(oldest), asOf),
                        "b0", bv[0], "b1", bv[1], "b2", bv[2], "b3", bv[3], "currency", po.currency()));
            }
        }
        rows.sort((a, b) -> { Map<String, Object> x = (Map<String, Object>) a, y = (Map<String, Object>) b; int c = String.valueOf(x.get("vendor")).compareTo(String.valueOf(y.get("vendor"))); return c != 0 ? c : String.valueOf(x.get("po")).compareTo(String.valueOf(y.get("po"))) != 0 ? String.valueOf(x.get("po")).compareTo(String.valueOf(y.get("po"))) : Long.compare(Data.lng(x, "poLine"), Data.lng(y, "poLine")); });
        List<Object> vendors = new ArrayList<>();
        perVendor.forEach((v, a) -> vendors.add(Data.mapOf("vendor", v, "balance", a[0], "b0", a[1], "b1", a[2], "b2", a[3], "b3", a[4])));
        return Data.mapOf("company", company, "asOf", asOf.toString(), "buckets", List.of(BUCKETS), "rows", rows, "vendors", vendors, "total", total, "b0", tb[0], "b1", tb[1], "b2", tb[2], "b3", tb[3], "invoicedAboveReceived", totalOver, "posts", false,
                "note", "Received and not yet invoiced, at the order price, aged from the receipt date (oldest receipt first is cleared by invoices). Nothing is posted and no accrual is reversed automatically: review the balance and clear it by invoice, or correct the receipt.");
    }
}
