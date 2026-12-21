package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.api.NonLeadingLedgerApi;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.AreaDepreciation;
import com.alphaxine.alphavyne.fi.internal.domain.Depreciation;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * FI-105 depreciation areas and FI-106 depreciation methods. An area (FI_DEP_AREA) is a valuation view of the assets: book, income-tax or group. Its depreciation comes from rules (FI_DEP_RULE: area x asset class)
 * that name a method row (FI_DEP_METHOD), a life, a rate and a residual; a derived area takes a share of its parent's depreciation. The values live per asset and area (FI_ASSET_AREA). A run (DEPAREARUN) computes an area
 * through a period, moves the values and, for a BOOK or GROUP area that names a non-leading ledger, posts the depreciation there through {@link NonLeadingLedgerApi}; an income-tax area never posts (A-13). The legacy
 * depreciation run (book 1 to the leading ledger, book 2 in the sub-ledger) is not touched. Off by default (fi.asset.areas.enabled); a rule that is not signed off is refused unless fi.asset.allow_unsigned_rates (A-13).
 */
@Service
public class FiAssetAreaService {
    public static final String SOURCE = "FI_DEPAREARUN";

    private final RecordStores stores;
    private final ConfigApi config;
    private final PostingApi posting;
    private final OrgDirectory org;
    private final List<NonLeadingLedgerApi> nl;
    private final Clock clock;

    @Autowired
    public FiAssetAreaService(RecordStores stores, ConfigApi config, PostingApi posting, OrgDirectory org, List<NonLeadingLedgerApi> nl, Clock clock) {
        this.stores = stores; this.config = config; this.posting = posting; this.org = org; this.nl = nl; this.clock = clock;
    }

    public static String valueCode(String asset, String area) { return asset + "_" + area; }

    private RecordStore st() { return stores.of("fi"); }

    public record Line(String asset, String assetClass, int months, long amount) {}

    public record Plan(List<Line> lines, List<Map<String, Object>> skipped, Map<String, Map<String, Object>> newValues, long total) {}

    private Doc area(String code, String company) {
        Doc a = W3.ref(stores, FiW3Assets.DEP_AREA, code);
        if (a == null || !"ACTIVE".equals(a.status())) throw new PlatformException.Invalid("Depreciation area " + code + " does not exist or is switched off.");
        String c = Data.str(a.data(), "companyCode");
        if (c != null && !c.equals(company)) throw new PlatformException.Invalid("Depreciation area " + code + " belongs to company code " + c + ".");
        return a;
    }

    private Doc rule(List<Doc> rules, String area, String cls, LocalDate on, String company) {
        for (Doc r : rules) {
            if (!area.equals(Data.str(r.data(), "area")) || !cls.equals(Data.str(r.data(), "assetClass")) || !W3.inForce(r, on)) continue;
            if (!W3.signed(r) && !config.bool(FiConfigKeys.ALLOW_UNSIGNED_RATES, company))
                throw new PlatformException.Conflict("The depreciation rule " + r.number() + " (area " + area + ", class " + cls + ") is not signed off: it needs the name, membership number and date of the signing accountant (approval A-13); "
                        + FiConfigKeys.ALLOW_UNSIGNED_RATES + " stays false outside dev and demo.");
            return r;
        }
        return null;
    }

    /** What a run of the area through the period would do. Writes nothing. {@code keyed}: asset to {units, manual amount} from the run lines. */
    public Plan plan(String company, String areaCode, YearMonth period, Map<String, long[]> keyed) {
        Doc area = area(areaCode, company);
        List<Doc> rules = W3.refs(stores, FiW3Assets.DEP_RULE);
        String derivedFrom = Data.str(area.data(), "derivedFrom");
        long pct = Data.lng(area.data(), "derivedPercentBp");
        List<Line> lines = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        Map<String, Map<String, Object>> vals = new LinkedHashMap<>();
        long total = 0;
        String policy = config.string(FiConfigKeys.DEPRECIATION_START, company);
        for (Doc a : st().list(RecordStore.Query.of(FiDocTypes.ASSET).company(company).status("ACTIVE").limit(20000))) {
            String cls = Data.str(a.data(), "assetClass");
            Doc cur = W3.ref(stores, FiW3Assets.ASSET_AREA, valueCode(a.number(), areaCode));
            Map<String, Object> v = cur == null ? new LinkedHashMap<>() : W3.copy(cur.data());
            long acc = Data.lng(v, "accum");
            int done = (int) Data.lng(v, "months");
            String doneStr = Data.str(v, "depreciatedTo");
            if (doneStr != null && !YearMonth.parse(doneStr).isBefore(period)) continue;
            if (derivedFrom != null && !derivedFrom.isBlank()) {
                Doc pv = W3.ref(stores, FiW3Assets.ASSET_AREA, valueCode(a.number(), derivedFrom));
                if (pv == null || Data.str(pv.data(), "depreciatedTo") == null || YearMonth.parse(Data.str(pv.data(), "depreciatedTo")).isBefore(period)) { skipped.add(skip(a, "the parent area " + derivedFrom + " is not depreciated through " + period)); continue; }
                long target = AreaDepreciation.share(Data.lng(pv.data(), "accum"), pct);
                long d = Math.max(0, target - acc);
                v.put("accum", acc + d); v.put("months", Data.lng(pv.data(), "months")); v.put("depreciatedTo", period.toString());
                finish(a, areaCode, v, vals);
                if (d > 0) { lines.add(new Line(a.number(), cls, 1, d)); total += d; }
                continue;
            }
            Doc r = rule(rules, areaCode, cls, period.atEndOfMonth(), company);
            if (r == null) { skipped.add(skip(a, "no depreciation rule for class " + cls + " in area " + areaCode)); continue; }
            Doc m = W3.ref(stores, FiW3Assets.DEP_METHOD, Data.str(r.data(), "method"));
            if (m == null || !"ACTIVE".equals(m.status())) { skipped.add(skip(a, "method " + Data.str(r.data(), "method") + " does not exist or is switched off")); continue; }
            String base = Data.str(m.data(), "baseMethod");
            if ("NONE".equals(base)) continue;
            String conv = Data.str(m.data(), "startConvention");
            YearMonth start = YearMonth.from(LocalDate.parse(Data.str(a.data(), "acquisitionDate")));
            if ("NEXT_MONTH".equals(conv == null ? policy : conv)) start = start.plusMonths(1);
            YearMonth next = doneStr == null ? start : YearMonth.parse(doneStr).plusMonths(1);
            if (next.isBefore(start)) next = start;
            if (next.isAfter(period)) continue;
            long basis = v.get("baseValue") != null ? Data.lng(v, "baseValue") : W3.gross(a);
            long residual = v.get("residual") != null ? Data.lng(v, "residual") : AreaDepreciation.share(basis, Data.lng(r.data(), "residualBp"));
            int life = (int) (v.get("lifeMonths") != null ? Data.lng(v, "lifeMonths") : Data.lng(r.data(), "lifeMonths"));
            int rate = (int) Data.lng(r.data(), "rateBp");
            long sum = 0;
            int months = 0;
            long[] k = keyed == null ? null : keyed.get(a.number());
            switch (base) {
                case "STRAIGHT_LINE" -> {
                    if (life <= 0) { skipped.add(skip(a, "rule " + r.number() + " has no useful life")); continue; }
                    for (YearMonth x = next; !x.isAfter(period); x = x.plusMonths(1)) { long d = Depreciation.straightLine(basis, residual, acc, life, done); acc += d; sum += d; done++; months++; }
                }
                case "WDV" -> {
                    if (rate <= 0 || rate > 10_000) { skipped.add(skip(a, "rule " + r.number() + " has no rate between 1 and 10000 basis points")); continue; }
                    for (YearMonth x = next; !x.isAfter(period); x = x.plusMonths(1)) { long d = Depreciation.decliningBalance(basis, residual, acc, rate); acc += d; sum += d; done++; months++; }
                }
                case "UNITS" -> {
                    long total2 = Data.lng(v, "unitsTotal");
                    if (total2 <= 0) { skipped.add(skip(a, "the total units of the asset in area " + areaCode + " are not set")); continue; }
                    if (k == null || k[0] <= 0) { skipped.add(skip(a, "no units were given for the period")); continue; }
                    sum = AreaDepreciation.units(basis, residual, acc, k[0], total2, Data.lng(v, "unitsDone"));
                    acc += sum; months = (int) (java.time.temporal.ChronoUnit.MONTHS.between(next, period) + 1); done += months; v.put("unitsDone", Data.lng(v, "unitsDone") + k[0]);
                }
                case "MANUAL" -> {
                    if (k == null || k[1] <= 0) { skipped.add(skip(a, "no manual depreciation was keyed for the period")); continue; }
                    sum = AreaDepreciation.manual(basis, residual, acc, k[1]);
                    acc += sum; months = (int) (java.time.temporal.ChronoUnit.MONTHS.between(next, period) + 1); done += months;
                }
                default -> { skipped.add(skip(a, "unknown calculation " + base)); continue; }
            }
            v.put("accum", acc); v.put("months", (long) done); v.put("depreciatedTo", period.toString());
            finish(a, areaCode, v, vals);
            lines.add(new Line(a.number(), cls, months, sum));
            total += sum;
        }
        return new Plan(lines, skipped, vals, total);
    }

    private static Map<String, Object> skip(Doc a, String why) { return Data.mapOf("asset", a.number(), "reason", why); }

    private void finish(Doc a, String area, Map<String, Object> v, Map<String, Map<String, Object>> vals) {
        v.put("asset", a.number()); v.put("area", area); v.put("companyCode", a.companyCode());
        vals.put(a.number(), v);
    }

    private void require(String company) {
        if (!config.bool(FiW3Assets.CFG_AREAS, company)) throw new PlatformException.Conflict("Depreciation areas are switched off (" + FiW3Assets.CFG_AREAS + ").");
    }

    /** Preview for a screen: nothing is stored. */
    public Map<String, Object> preview(String company, String areaCode, String period) {
        require(company);
        Plan p = plan(company, areaCode, ym(period), null);
        return Data.mapOf("companyCode", company, "area", areaCode, "period", period, "lines", p.lines().stream().map(l -> Data.mapOf("asset", l.asset(), "assetClass", l.assetClass(), "months", (long) l.months(), "amount", l.amount())).toList(), "skipped", p.skipped(), "total", p.total());
    }

    static YearMonth ym(String s) {
        try { return YearMonth.parse(s); } catch (RuntimeException e) { throw new PlatformException.Invalid("Period must look like 2026-11."); }
    }

    /** Posts a run document (DEPAREARUN): moves the area values and, for an area with a non-leading ledger, posts the depreciation there. */
    Doc post(Doc run, Principal by) {
        String company = run.companyCode(), areaCode = Data.str(run.data(), "area");
        require(company);
        Doc area = area(areaCode, company);
        YearMonth period = ym(Data.str(run.data(), "period"));
        for (Doc o : st().list(RecordStore.Query.of(FiW3Assets.AREA_RUN).company(company).status("POSTED").data("area", areaCode).limit(5000)))
            if (!YearMonth.parse(Data.str(o.data(), "period")).isBefore(period)) throw new PlatformException.Conflict("Area " + areaCode + " is already depreciated through " + Data.str(o.data(), "period") + " (run " + o.number() + "); runs must go forward.");
        Map<String, long[]> keyed = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(run.data())) {
            String asset = Data.str(l, "asset");
            if (asset == null) continue;
            long[] k = keyed.computeIfAbsent(asset, x -> new long[2]);
            k[0] += Data.lng(l, "units"); k[1] += Data.lng(l, "amount");
        }
        Plan p = plan(company, areaCode, period, keyed);
        String ledger = Data.str(area.data(), "ledger");
        String type = Data.str(area.data(), "areaType");
        String ledgerDoc = null;
        if (ledger != null && !ledger.isBlank()) {
            if ("TAX".equals(type)) throw new PlatformException.Conflict("An income-tax area never posts to a ledger (approval A-13).");
            if (nl.isEmpty() || !nl.get(0).isNonLeading(company, ledger)) throw new PlatformException.Conflict("Ledger " + ledger + " is not an active non-leading ledger of company code " + company + "; the run is refused.");
            if (p.total() <= 0) throw new PlatformException.Invalid("Nothing to depreciate in area " + areaCode + " through " + period + ".");
            Map<String, Long> byClass = new LinkedHashMap<>();
            for (Line l : p.lines()) if (l.amount() > 0) byClass.merge(l.assetClass(), l.amount(), Long::sum);
            List<PostingRequest.Item> items = new ArrayList<>();
            byClass.forEach((c, amt) -> items.add(new PostingRequest.Item("AMOUNT", amt, Map.of("materialGroup", c), "Depreciation " + c + " " + period + " area " + areaCode)));
            LocalDate date = LocalDate.parse(Data.str(run.data(), "postingDate"));
            var res = nl.get(0).post(ledger, new PostingRequest(BusinessEvents.DEPRECIATION_RUN, company, date, org.companyCurrency(company).orElse("INR"), "fi", SOURCE, run.number(), null, "Depreciation " + period + " area " + areaCode, null, Map.of(), items, List.of(), by.username()));
            ledgerDoc = res.documentNumber();
        }
        Instant now = clock.instant();
        List<Map<String, Object>> detail = new ArrayList<>();
        for (Line l : p.lines()) detail.add(Data.mapOf("asset", l.asset(), "assetClass", l.assetClass(), "months", (long) l.months(), "amount", l.amount()));
        for (Map<String, Object> v : p.newValues().values()) save(v, by.username(), now);
        Map<String, Object> d = W3.copy(run.data());
        d.put("total", p.total()); d.put("assets", (long) p.lines().size()); d.put("detail", detail); d.put("skipped", p.skipped()); d.put("areaType", type);
        if (ledgerDoc != null) d.put("ledgerDocument", ledgerDoc);
        d.put("note", ledgerDoc != null ? "Posted to non-leading ledger " + ledger + "; the leading ledger is not changed." : "Values kept in the asset sub-ledger only; nothing is posted.");
        return run.withData(d).withAmount(p.total());
    }

    private void save(Map<String, Object> v, String by, Instant now) {
        String code = valueCode(Data.str(v, "asset"), Data.str(v, "area"));
        Doc cur = W3.ref(stores, FiW3Assets.ASSET_AREA, code);
        if (cur == null) st().insert(new Doc(0, "ref." + FiW3Assets.ASSET_AREA, code, Data.str(v, "companyCode"), "ACTIVE", null, null, null, 0, v, by, now, by, now, 0));
        else W3.update(st(), W3.replaceData(cur, v, by, now));
    }

    /** Changes the useful life of one area of an asset; later months catch up prospectively (the remaining depreciable amount is spread over the remaining life). */
    public Map<String, Object> changeLife(String company, String asset, String areaCode, long newLife, Principal by) {
        require(company);
        Doc area = area(areaCode, company);
        Doc a = st().find(FiDocTypes.ASSET, asset).orElseThrow(() -> new PlatformException.Invalid("Asset " + asset + " does not exist."));
        if (!a.companyCode().equals(company)) throw new PlatformException.Invalid("Asset " + asset + " belongs to company code " + a.companyCode() + ".");
        Doc cur = W3.ref(stores, FiW3Assets.ASSET_AREA, valueCode(asset, areaCode));
        Map<String, Object> v = cur == null ? new LinkedHashMap<>() : W3.copy(cur.data());
        long done = Data.lng(v, "months");
        if (newLife <= done) throw new PlatformException.Invalid("The new life (" + newLife + " months) must be longer than the months already depreciated (" + done + ").");
        v.put("asset", asset); v.put("area", areaCode); v.put("companyCode", company); v.put("lifeMonths", newLife);
        save(v, by.username(), clock.instant());
        return Data.mapOf("asset", asset, "area", area.number(), "lifeMonths", newLife, "monthsDepreciated", done, "note", "Prospective: depreciation already booked is not changed.");
    }

    /** Values of the areas of the assets of a company: the legacy books 1 and 2 and every configured area. */
    public Map<String, Object> report(String company, String areaFilter) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Doc> assets = new LinkedHashMap<>();
        for (Doc a : st().list(RecordStore.Query.of(FiDocTypes.ASSET).company(company).limit(20000))) if (!"DRAFT".equals(a.status())) assets.put(a.number(), a);
        if (areaFilter == null || areaFilter.isBlank() || "BOOK1".equals(areaFilter)) for (Doc a : assets.values())
            rows.add(row(a, "BOOK1", "BOOK", "leading ledger", W3.gross(a), Data.lng(a.data(), "accumDep"), "DISPOSED".equals(a.status())));
        if (areaFilter == null || areaFilter.isBlank() || "BOOK2".equals(areaFilter)) for (Doc a : assets.values()) if (a.data().get("method2") != null)
            rows.add(row(a, "BOOK2", "TAX", "sub-ledger only", W3.gross(a), Data.lng(a.data(), "accumDep2"), "DISPOSED".equals(a.status())));
        Map<String, Doc> areaDocs = new LinkedHashMap<>();
        for (Doc d : W3.refs(stores, FiW3Assets.DEP_AREA)) areaDocs.put(d.number(), d);
        for (Doc v : st().list(RecordStore.Query.of("ref." + FiW3Assets.ASSET_AREA).company(company).status("ACTIVE").limit(50000))) {
            String code = Data.str(v.data(), "area");
            if (areaFilter != null && !areaFilter.isBlank() && !areaFilter.equals(code)) continue;
            Doc a = assets.get(Data.str(v.data(), "asset"));
            if (a == null) continue;
            Doc ad = areaDocs.get(code);
            long base = v.data().get("baseValue") != null ? Data.lng(v.data(), "baseValue") : W3.gross(a);
            rows.add(row(a, code, ad == null ? "?" : Data.str(ad.data(), "areaType"), ad != null && Data.str(ad.data(), "ledger") != null ? "ledger " + Data.str(ad.data(), "ledger") : "sub-ledger only", base, Data.lng(v.data(), "accum"), "DISPOSED".equals(a.status())));
        }
        rows.sort((x, y) -> (x.get("asset") + "|" + x.get("area")).compareTo(y.get("asset") + "|" + y.get("area")));
        long cost = 0, acc = 0;
        for (Map<String, Object> r : rows) { cost += Data.lng(r, "gross"); acc += Data.lng(r, "accumulated"); }
        return Data.mapOf("companyCode", company, "rows", rows, "note", "BOOK1 is the leading ledger; BOOK2 and income-tax areas are never posted. Net book value of a disposed asset is 0.");
    }

    private static Map<String, Object> row(Doc a, String area, String type, String posting, long gross, long accum, boolean disposed) {
        return Data.mapOf("asset", a.number(), "description", Data.str(a.data(), "description"), "assetClass", Data.str(a.data(), "assetClass"), "area", area, "areaType", type, "posting", posting,
                "gross", disposed ? 0L : gross, "accumulated", disposed ? 0L : accum, "netBookValue", disposed ? 0L : gross - accum);
    }
}
