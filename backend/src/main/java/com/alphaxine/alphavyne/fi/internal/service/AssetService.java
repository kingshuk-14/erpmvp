package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Depreciation;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Fixed-asset accounting (FI-004): capitalisation, monthly depreciation in two books, revaluation (provisional) and disposal. Every money movement is
 * posted through {@link PostingApi} in the caller's transaction. The GL carries book 1; book 2 (parallel GAAP) is tracked in the asset sub-ledger only
 * (parallel-ledger postings need an accounting decision: A-13).
 */
@Service
public class AssetService {
    public static final String SOURCE_ASSET = "FI_ASSET", SOURCE_RUN = "FI_DEPRUN";

    private final RecordStores stores;
    private final PostingApi posting;
    private final DocumentLinks links;
    private final OrgDirectory org;
    private final ConfigApi config;

    public AssetService(RecordStores stores, PostingApi posting, DocumentLinks links, OrgDirectory org, ConfigApi config) {
        this.stores = stores;
        this.posting = posting;
        this.links = links;
        this.org = org;
        this.config = config;
    }

    RecordStore store() { return stores.of("fi"); }

    // ---- helpers ----------------------------------------------------------------------------------------------------------

    static YearMonth startMonth(LocalDate acquisition, String policy) {
        YearMonth m = YearMonth.from(acquisition);
        return "NEXT_MONTH".equals(policy) ? m.plusMonths(1) : m;
    }

    public String depreciationStartPolicy() { return config.string(FiConfigKeys.DEPRECIATION_START, "*"); }

    /** The sign-off of an asset-class row is complete only with name, membership number and date (A-13); nobody's name is ever written here by the product. */
    public static boolean signedOff(Doc cls) {
        return Data.str(cls.data(), "signOffName") != null && Data.str(cls.data(), "signOffMembership") != null && Data.str(cls.data(), "signOffDate") != null;
    }

    /** The class row for use (depreciation run, ASSET_OPENING importer): refused while unsigned unless fi.asset.allow_unsigned_rates is true, and outside its effective dates. */
    public Doc classForUse(String code, LocalDate on) {
        Doc c = assetClass(code);
        if (!"ACTIVE".equals(c.status())) throw new PlatformException.Invalid("Asset class " + code + " is switched off.");
        if (!signedOff(c) && !config.bool(FiConfigKeys.ALLOW_UNSIGNED_RATES, "*"))
            throw new PlatformException.Conflict("The depreciation rate table is not signed off: asset class " + code + " has no sign-off name, membership number and date. The CA signs the table (approval A-13); "
                    + FiConfigKeys.ALLOW_UNSIGNED_RATES + " stays false outside dev and demo.");
        String from = Data.str(c.data(), "effectiveFrom"), to = Data.str(c.data(), "effectiveTo");
        if (on != null && ((from != null && on.isBefore(LocalDate.parse(from))) || (to != null && on.isAfter(LocalDate.parse(to)))))
            throw new PlatformException.Conflict("The rates of asset class " + code + " are not in force on " + on + " (effective " + from + " to " + (to == null ? "open" : to) + ").");
        return c;
    }

    public Doc assetClass(String code) { return store().find("ref." + FiDocTypes.ASSET_CLASS, code).orElseThrow(() -> new PlatformException.Invalid("Asset class " + code + " does not exist.")); }

    private static long gross(Doc a) { return Data.lng(a.data(), "acquisitionCost") + Data.lng(a.data(), "revalAdj"); }

    private PostingResult post(Doc a, String event, LocalDate date, List<PostingRequest.Item> items, Principal by, String sourceType, String sourceId) {
        return posting.post(new PostingRequest(event, a.companyCode(), date, a.currency(), "fi", sourceType, sourceId, null, null, null,
                Map.of("materialGroup", Data.str(a.data(), "assetClass")), items, List.of(new DocumentRef(SOURCE_ASSET, a.number())), by.username()));
    }

    // ---- DocHook for ASSET --------------------------------------------------------------------------------------------------

    /** Validation and class defaults on save. */
    Doc beforeSaveAsset(Doc d) {
        List<String> errors = new ArrayList<>();
        String local = org.companyCurrency(d.companyCode()).orElse(null);
        if (local != null && !local.equals(d.currency())) errors.add("Assets are kept in the company currency (" + local + "); foreign-currency assets are not supported.");
        long cost = Data.lng(d.data(), "acquisitionCost"), residual = Data.lng(d.data(), "residualValue");
        if (cost <= 0) errors.add("Acquisition cost must be positive.");
        if (residual > cost) errors.add("Residual value cannot exceed the acquisition cost.");
        Doc cls = store().find("ref." + FiDocTypes.ASSET_CLASS, Data.str(d.data(), "assetClass")).orElse(null);
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        if (cls != null) {
            for (String[] m : new String[][] {{"method", "defaultMethod"}, {"lifeMonths", "defaultLifeMonths"}, {"rateBp", "defaultRateBp"}}) {
                if (data.get(m[0]) == null && cls.data().get(m[1]) != null) data.put(m[0], cls.data().get(m[1]));
            }
        }
        if (data.get("method") == null) errors.add("Depreciation method is required (set it on the asset or as the asset class default).");
        else if ("STRAIGHT_LINE".equals(data.get("method")) && Data.lng(data, "lifeMonths") <= 0) errors.add("Useful life (months) is required for straight-line depreciation.");
        else if ("DECLINING_BALANCE".equals(data.get("method")) && (Data.lng(data, "rateBp") <= 0 || Data.lng(data, "rateBp") > 10_000)) errors.add("Declining-balance rate must be between 1 and 10000 basis points per year.");
        if (data.get("method2") != null) {
            if ("STRAIGHT_LINE".equals(data.get("method2")) && Data.lng(data, "lifeMonths2") <= 0) errors.add("Book 2: useful life (months) is required for straight-line depreciation.");
            if ("DECLINING_BALANCE".equals(data.get("method2")) && (Data.lng(data, "rateBp2") <= 0 || Data.lng(data, "rateBp2") > 10_000)) errors.add("Book 2: declining-balance rate must be between 1 and 10000 basis points per year.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withData(data);
    }

    Doc onAssetTransition(Doc a, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "capitalise" -> capitalise(a, by);
            case "revalue" -> revalue(a, params, by);
            case "dispose" -> dispose(a, params, by);
            default -> throw new PlatformException.Invalid("Unknown action " + action);
        };
    }

    private Doc capitalise(Doc a, Principal by) {
        LocalDate date = LocalDate.parse(Data.str(a.data(), "acquisitionDate"));
        PostingResult r = post(a, BusinessEvents.ASSET_ACQUISITION, date, List.of(new PostingRequest.Item("AMOUNT", Data.lng(a.data(), "acquisitionCost"))), by, SOURCE_ASSET, a.number());
        Map<String, Object> d = new LinkedHashMap<>(a.data());
        d.put("capitalisedDoc", r.documentId());
        d.put("monthsDepreciated", 0L); d.put("accumDep", 0L); d.put("accumDep2", 0L); d.put("revalAdj", 0L);
        return a.withData(d);
    }

    private Doc revalue(Doc a, Map<String, Object> params, Principal by) {
        long newGross = Data.lng(params, "newGrossValue");
        long delta = newGross - gross(a);
        if (delta == 0) throw new PlatformException.Invalid("The new gross value equals the current gross value (" + gross(a) + ").");
        if (newGross - Data.lng(a.data(), "accumDep") < Data.lng(a.data(), "residualValue")) throw new PlatformException.Invalid("The new gross value would put the net book value below the residual value.");
        LocalDate date = LocalDate.parse(Data.str(params, "revaluationDate"));
        PostingResult r = post(a, BusinessEvents.ASSET_REVALUATION, date,
                List.of(new PostingRequest.Item(delta > 0 ? "INCREASE" : "DECREASE", Math.abs(delta))), by, SOURCE_ASSET, a.number() + "/REVAL/" + date);
        Map<String, Object> d = new LinkedHashMap<>(a.data());
        d.put("revalAdj", Data.lng(a.data(), "revalAdj") + delta);
        d.put("lastRevaluationDoc", r.documentId());
        List<Object> log = a.data().get("revalLog") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();   // FI-114: dated history for the movement schedule
        log.add(Data.mapOf("date", date.toString(), "delta", delta));
        d.put("revalLog", log);
        return a.withData(d);
    }

    private Doc dispose(Doc a, Map<String, Object> params, Principal by) {
        LocalDate date = LocalDate.parse(Data.str(params, "disposalDate"));
        long proceeds = Data.lng(params, "proceeds");
        YearMonth lastNeeded = YearMonth.from(date).minusMonths(1);
        String done = Data.str(a.data(), "depreciatedTo");
        YearMonth start = startMonth(LocalDate.parse(Data.str(a.data(), "acquisitionDate")), config.string(FiConfigKeys.DEPRECIATION_START, "*"));
        boolean fully = Data.lng(a.data(), "monthsDepreciated") > 0 && lifeDone(a);
        if (!fully && !lastNeeded.isBefore(start) && (done == null || YearMonth.parse(done).isBefore(lastNeeded))) {
            throw new PlatformException.Invalid("Run depreciation up to " + lastNeeded + " before disposing of the asset (depreciated to " + (done == null ? "nothing" : done) + ").");
        }
        long cost = gross(a), accum = Data.lng(a.data(), "accumDep");
        long nbv = cost - accum;
        List<PostingRequest.Item> items = new ArrayList<>();
        items.add(new PostingRequest.Item("COST", cost));
        if (accum > 0) items.add(new PostingRequest.Item("ACCUM", accum));
        if (proceeds > 0) items.add(new PostingRequest.Item("PROCEEDS", proceeds));
        long result = proceeds - nbv;
        if (result > 0) items.add(new PostingRequest.Item("GAIN", result));
        if (result < 0) items.add(new PostingRequest.Item("LOSS", -result));
        PostingResult r = post(a, BusinessEvents.ASSET_DISPOSAL, date, items, by, SOURCE_ASSET, a.number() + "/DISPOSAL");
        Map<String, Object> d = new LinkedHashMap<>(a.data());
        d.put("disposalDoc", r.documentId()); d.put("disposalDate", date.toString()); d.put("disposalProceeds", proceeds); d.put("disposalResult", result);
        return a.withData(d);
    }

    private boolean lifeDone(Doc a) {
        return "STRAIGHT_LINE".equals(Data.str(a.data(), "method")) && Data.lng(a.data(), "monthsDepreciated") >= Data.lng(a.data(), "lifeMonths");
    }

    // ---- depreciation run -------------------------------------------------------------------------------------------------------

    public record RunLine(String asset, String assetClass, int months, long book1, long book2) {}

    /** Computes (does not store) what a run through {@code period} would depreciate for one company. */
    public List<RunLine> plan(String company, YearMonth period, Map<String, Doc> updated) {
        String policy = config.string(FiConfigKeys.DEPRECIATION_START, "*");
        List<RunLine> out = new ArrayList<>();
        for (Doc a : store().list(RecordStore.Query.of(FiDocTypes.ASSET).company(company).status("ACTIVE").limit(5000))) {
            YearMonth start = startMonth(LocalDate.parse(Data.str(a.data(), "acquisitionDate")), policy);
            String doneStr = Data.str(a.data(), "depreciatedTo");
            YearMonth next = doneStr == null ? start : YearMonth.parse(doneStr).plusMonths(1);
            if (next.isBefore(start)) next = start;
            long basis = gross(a), residual = Data.lng(a.data(), "residualValue");
            long acc1 = Data.lng(a.data(), "accumDep"), acc2 = Data.lng(a.data(), "accumDep2");
            int done = (int) Data.lng(a.data(), "monthsDepreciated");
            long sum1 = 0, sum2 = 0;
            int months = 0;
            YearMonth last = null;
            for (YearMonth m = next; !m.isAfter(period); m = m.plusMonths(1)) {
                long d1 = Depreciation.month(Data.str(a.data(), "method"), basis, residual, acc1, (int) Data.lng(a.data(), "lifeMonths"), (int) Data.lng(a.data(), "rateBp"), done);
                long d2 = a.data().get("method2") == null ? 0 : Depreciation.month(Data.str(a.data(), "method2"), basis, residual, acc2, (int) Data.lng(a.data(), "lifeMonths2"), (int) Data.lng(a.data(), "rateBp2"), done);
                acc1 += d1; acc2 += d2; sum1 += d1; sum2 += d2; done++; months++; last = m;
            }
            if (months == 0) continue;
            Map<String, Object> d = new LinkedHashMap<>(a.data());
            d.put("accumDep", acc1); d.put("accumDep2", acc2); d.put("monthsDepreciated", (long) done); d.put("depreciatedTo", last.toString());
            if (updated != null) updated.put(a.number(), a.withData(d));
            out.add(new RunLine(a.number(), Data.str(a.data(), "assetClass"), months, sum1, sum2));
        }
        return out;
    }

    Doc runDepreciation(Doc run, Principal by) {
        String company = run.companyCode();
        YearMonth period;
        try { period = YearMonth.parse(Data.str(run.data(), "period")); }
        catch (RuntimeException e) { throw new PlatformException.Invalid("Period must look like 2026-11."); }
        for (Doc o : store().list(RecordStore.Query.of(FiDocTypes.DEPRUN).company(company).status("POSTED").limit(1000))) {
            if (!YearMonth.parse(Data.str(o.data(), "period")).isBefore(period)) {
                throw new PlatformException.Conflict("Depreciation for company " + company + " is already posted through " + Data.str(o.data(), "period") + " (run " + o.number() + "); runs must go forward.");
            }
        }
        Map<String, Doc> updated = new LinkedHashMap<>();
        List<RunLine> lines = plan(company, period, updated);
        for (String cls : lines.stream().map(RunLine::assetClass).distinct().toList()) classForUse(cls, period.atEndOfMonth());   // the table must be signed (A-13)
        Map<String, Long> byClass = new LinkedHashMap<>();
        long total = 0;
        for (RunLine l : lines) { byClass.merge(l.assetClass(), l.book1(), Long::sum); total += l.book1(); }
        if (total <= 0) throw new PlatformException.Invalid("Nothing to depreciate for company " + company + " through " + period + ".");
        List<PostingRequest.Item> items = new ArrayList<>();
        byClass.forEach((cls, amt) -> { if (amt > 0) items.add(new PostingRequest.Item("AMOUNT", amt, Map.of("materialGroup", cls), "Depreciation " + cls + " " + period)); });
        LocalDate date = LocalDate.parse(Data.str(run.data(), "postingDate"));
        PostingResult r = posting.post(new PostingRequest(BusinessEvents.DEPRECIATION_RUN, company, date, run.currency() == null ? org.companyCurrency(company).orElse("INR") : run.currency(),
                "fi", SOURCE_RUN, run.number(), null, "Depreciation " + period, null, Map.of(), items, List.of(), by.username()));
        long book2 = 0;
        List<Map<String, Object>> detail = new ArrayList<>();
        for (RunLine l : lines) {
            book2 += l.book2();
            detail.add(Data.mapOf("asset", l.asset(), "assetClass", l.assetClass(), "months", (long) l.months(), "book1", l.book1(), "book2", l.book2()));
            Doc a = updated.get(l.asset());
            if (!store().update(new Doc(a.id(), a.kind(), a.number(), a.companyCode(), a.status(), a.partnerId(), a.docDate(), a.currency(), a.amount(), a.data(),
                    a.createdBy(), a.createdAt(), by.username(), run.updatedAt(), a.version()))) throw new PlatformException.Conflict("Asset " + l.asset() + " was changed during the run; retry.");
            links.link(new DocumentRef(SOURCE_ASSET, l.asset()), new DocumentRef(BusinessEvents.FI_DOCUMENT, r.documentId()), DocumentLinks.Kind.FOLLOW_ON, company, by.username());
        }
        Map<String, Object> d = new LinkedHashMap<>(run.data());
        d.put("fiDocument", r.documentId()); d.put("totalBook1", total); d.put("totalBook2", book2); d.put("assets", (long) lines.size()); d.put("detail", detail);
        d.put("note", "Book 1 is posted to the general ledger; book 2 is tracked in the asset sub-ledger only.");
        return run.withData(d).withAmount(total);
    }

    // ---- register -----------------------------------------------------------------------------------------------------------------

    public record RegisterRow(String asset, String description, String assetClass, String status, long cost, long revaluation, long accumulated, long netBookValue, long accumulated2, long netBookValue2) {}

    public record Register(String companyCode, List<RegisterRow> rows, long totalCost, long totalAccumulated, long totalNetBookValue) {}

    public Register register(String company, String status) {
        List<RegisterRow> rows = new ArrayList<>();
        long c = 0, a = 0;
        for (Doc d : store().list(RecordStore.Query.of(FiDocTypes.ASSET).company(company).limit(5000))) {
            if (status != null && !status.isBlank() && !status.equals(d.status())) continue;
            if (d.status().equals("DRAFT")) continue;
            long cost = Data.lng(d.data(), "acquisitionCost"), reval = Data.lng(d.data(), "revalAdj"), acc = Data.lng(d.data(), "accumDep"), acc2 = Data.lng(d.data(), "accumDep2");
            boolean disposed = d.status().equals("DISPOSED");
            long nbv = disposed ? 0 : cost + reval - acc;
            rows.add(new RegisterRow(d.number(), Data.str(d.data(), "description"), Data.str(d.data(), "assetClass"), d.status(), cost, reval, acc, nbv, acc2, disposed ? 0 : cost + reval - acc2));
            if (!disposed) { c += cost + reval; a += acc; }
        }
        rows.sort(java.util.Comparator.comparing(RegisterRow::asset));
        return new Register(company, rows, c, a, c - a);
    }

    public Optional<Doc> asset(String number) { return store().find(FiDocTypes.ASSET, number); }
}
