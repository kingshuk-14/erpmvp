package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * FI-114: the fixed-asset movement schedule (opening, additions, revaluation, disposals, closing of the gross block; opening, charge, disposals, closing of the accumulated depreciation; opening and closing
 * net block) per asset class for any date range, and a month-by-month depreciation forecast. Read-only, book 1 (the book that posts to the ledger). The columns are what a statutory note to the accounts
 * or a tax-audit asset clause needs; the layout and the statutory headings are the preparer's. The movement is derived from the asset register and the posted depreciation runs, so it ties to the register:
 * closing gross, closing accumulated depreciation and closing net block of a date on which every run is posted equal the register totals.
 */
@Service
public class AssetScheduleService {
    private final RecordStores stores;
    private final AssetService assets;

    public AssetScheduleService(RecordStores stores, AssetService assets) { this.stores = stores; this.assets = assets; }

    private RecordStore store() { return stores.of("fi"); }

    private record Reval(LocalDate date, long delta) {}

    private static List<Reval> revals(Doc a, LocalDate acquisition) {
        List<Reval> out = new ArrayList<>();
        long logged = 0;
        if (a.data().get("revalLog") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked") Map<String, Object> x = (Map<String, Object>) m;
            out.add(new Reval(LocalDate.parse(Data.str(x, "date")), Data.lng(x, "delta")));
            logged += Data.lng(x, "delta");
        }
        long unlogged = Data.lng(a.data(), "revalAdj") - logged;
        if (unlogged != 0) out.add(new Reval(acquisition, unlogged));   // a revaluation before dated history existed: shown from the acquisition date
        return out;
    }

    private static long sum(List<Reval> r, java.util.function.Predicate<LocalDate> when) { return r.stream().filter(x -> when.test(x.date())).mapToLong(Reval::delta).sum(); }

    /** Posted depreciation (book 1) per asset and period of the company. */
    private Map<String, Map<YearMonth, Long>> runs(String company) {
        Map<String, Map<YearMonth, Long>> out = new LinkedHashMap<>();
        for (Doc r : store().list(RecordStore.Query.of(FiDocTypes.DEPRUN).company(company).status("POSTED").limit(5000))) {
            YearMonth p = YearMonth.parse(Data.str(r.data(), "period"));
            if (r.data().get("detail") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) {
                @SuppressWarnings("unchecked") Map<String, Object> x = (Map<String, Object>) m;
                out.computeIfAbsent(Data.str(x, "asset"), k -> new TreeMap<>()).merge(p, Data.lng(x, "book1"), Long::sum);
            }
        }
        return out;
    }

    public Map<String, Object> schedule(String company, LocalDate from, LocalDate to) {
        if (from == null || to == null) throw new PlatformException.Invalid("Give the period: from and to.");
        if (to.isBefore(from)) throw new PlatformException.Invalid("The end date is before the start date.");
        Map<String, Map<YearMonth, Long>> runs = runs(company);
        YearMonth fromM = YearMonth.from(from), toM = YearMonth.from(to);
        Map<String, long[]> byClass = new TreeMap<>();   // openGross, additions, revaluation, disposals, closeGross, openAcc, charge, accDisposals, closeAcc
        List<String> warnings = new ArrayList<>();
        int counted = 0;
        for (Doc a : store().list(RecordStore.Query.of(FiDocTypes.ASSET).company(company).limit(10000))) {
            if ("DRAFT".equals(a.status())) continue;
            LocalDate acq = LocalDate.parse(Data.str(a.data(), "acquisitionDate"));
            LocalDate dd = Data.str(a.data(), "disposalDate") == null ? null : LocalDate.parse(Data.str(a.data(), "disposalDate"));
            if (acq.isAfter(to) || (dd != null && dd.isBefore(from))) continue;
            counted++;
            long cost = Data.lng(a.data(), "acquisitionCost"), accumNow = Data.lng(a.data(), "accumDep");
            List<Reval> rv = revals(a, acq);
            if (rv.stream().anyMatch(x -> x.date().equals(acq)) && Data.lng(a.data(), "revalAdj") != 0 && !(a.data().get("revalLog") instanceof List<?>)) warnings.add("Asset " + a.number() + " was revalued before dated history was kept: the revaluation is shown from its acquisition date.");
            long[] c = byClass.computeIfAbsent(Data.str(a.data(), "assetClass"), k -> new long[9]);
            boolean acquiredBefore = acq.isBefore(from), disposedInWindow = dd != null && !dd.isAfter(to) && !dd.isBefore(from), goneByEnd = dd != null && !dd.isAfter(to);
            if (acquiredBefore) c[0] += cost + sum(rv, d -> d.isBefore(from));
            else c[1] += cost;
            c[2] += sum(rv, d -> !d.isBefore(from) && !d.isAfter(to) && (dd == null || !d.isAfter(dd)));
            if (disposedInWindow) c[3] += cost + sum(rv, d -> !d.isAfter(dd));
            if (!goneByEnd) c[4] += cost + sum(rv, d -> !d.isAfter(to));
            Map<YearMonth, Long> mine = runs.getOrDefault(a.number(), Map.of());
            long charge = 0, after = 0;
            for (Map.Entry<YearMonth, Long> e : mine.entrySet()) {
                if (!e.getKey().isBefore(fromM) && !e.getKey().isAfter(toM)) charge += e.getValue();
                if (e.getKey().isAfter(toM)) after += e.getValue();
            }
            c[6] += charge;
            if (goneByEnd) { c[5] += accumNow - charge; if (disposedInWindow) c[7] += accumNow; }
            else { long closeAcc = accumNow - after; c[8] += closeAcc; c[5] += closeAcc - charge; }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long[] tot = new long[9];
        for (Map.Entry<String, long[]> e : byClass.entrySet()) {
            long[] c = e.getValue();
            for (int i = 0; i < 9; i++) tot[i] += c[i];
            rows.add(row(e.getKey(), c));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", company); out.put("from", from.toString()); out.put("to", to.toString()); out.put("book", "BOOK_1 (the book that posts to the general ledger)");
        out.put("assets", (long) counted); out.put("rows", rows); out.put("total", row("TOTAL", tot)); out.put("warnings", warnings);
        out.put("balanced", rows.stream().allMatch(r -> Data.lng(r, "grossCheck") == 0 && Data.lng(r, "accumulatedCheck") == 0));
        return out;
    }

    private Map<String, Object> row(String cls, long[] c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("assetClass", cls);
        m.put("openingGross", c[0]); m.put("additions", c[1]); m.put("revaluation", c[2]); m.put("disposals", c[3]); m.put("closingGross", c[4]);
        m.put("openingAccumulated", c[5]); m.put("depreciationCharge", c[6]); m.put("accumulatedOnDisposals", c[7]); m.put("closingAccumulated", c[8]);
        m.put("openingNetBlock", c[0] - c[5]); m.put("closingNetBlock", c[4] - c[8]);
        m.put("grossCheck", c[0] + c[1] + c[2] - c[3] - c[4]);   // 0 when the movement explains the closing gross block
        m.put("accumulatedCheck", c[5] + c[6] - c[7] - c[8]);
        return m;
    }

    /** Depreciation to come, month by month, for {@code months} months from {@code start}; the first month also carries any months not yet run before it (shown as catch-up). Nothing is written. */
    public Map<String, Object> forecast(String company, YearMonth start, int months) {
        if (months < 1 || months > 120) throw new PlatformException.Invalid("Give 1 to 120 months.");
        List<Map<String, Object>> rows = new ArrayList<>();
        long before = total(assets.plan(company, start.minusMonths(1), null), false)[0];
        long prev1 = before, prev2 = total(assets.plan(company, start.minusMonths(1), null), false)[1];
        long sum1 = 0, sum2 = 0;
        Map<String, Long> prevClass = classTotals(assets.plan(company, start.minusMonths(1), null));
        for (int i = 0; i < months; i++) {
            YearMonth m = start.plusMonths(i);
            List<AssetService.RunLine> plan = assets.plan(company, m, null);
            long[] t = total(plan, false);
            Map<String, Long> cls = classTotals(plan), delta = new TreeMap<>();
            cls.forEach((k, v) -> delta.put(k, v - prevClass.getOrDefault(k, 0L)));
            rows.add(Data.mapOf("period", m.toString(), "book1", t[0] - prev1, "book2", t[1] - prev2, "byClass", delta));
            sum1 += t[0] - prev1; sum2 += t[1] - prev2;
            prev1 = t[0]; prev2 = t[1]; prevClass.clear(); prevClass.putAll(cls);
        }
        return Data.mapOf("companyCode", company, "start", start.toString(), "months", (long) months, "catchUpBook1", before, "rows", rows, "totalBook1", sum1, "totalBook2", sum2,
                "note", "Straight-line and declining-balance depreciation of the active assets from their current state; assets still to be capitalised, disposals and revaluations are not forecast. Book 2 is the sub-ledger book and never posts.");
    }

    private static long[] total(List<AssetService.RunLine> l, boolean unused) { return new long[] {l.stream().mapToLong(AssetService.RunLine::book1).sum(), l.stream().mapToLong(AssetService.RunLine::book2).sum()}; }

    private static Map<String, Long> classTotals(List<AssetService.RunLine> l) {
        Map<String, Long> m = new TreeMap<>();
        for (AssetService.RunLine r : l) m.merge(r.assetClass(), r.book1(), Long::sum);
        return m;
    }
}
