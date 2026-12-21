package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * ASSET_OPENING (A-810): the fixed-asset register at cut-over. One row per asset. For each company code and cut-over date it posts ONE opening journal (type MIGRATION) through
 * {@code PostingApi.postOpening}: Dr asset cost, Cr accumulated depreciation, Cr (or Dr) the migration clearing account for the written-down value; and it loads each asset into the register as an
 * ACTIVE asset directly, bypassing the capitalise posting (which would post the cost a second time). Useful life, residual and the book-2 rate come from the asset-class table (A-13), never from the file;
 * the load is REFUSED while that table is unsigned unless fi.asset.allow_unsigned_rates is true. Validation never writes (dry run); every bad row is rejected with its reason.
 */
@Component
public class AssetOpeningImporter implements ImportHandler {
    private final AssetService assets;
    private final LedgerService ledger;
    private final LedgerStore store;
    private final PostingApi posting;
    private final OrgDirectory org;
    private final MasterDataDirectory md;
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final Clock clock;

    public AssetOpeningImporter(AssetService assets, LedgerService ledger, LedgerStore store, PostingApi posting, OrgDirectory org, MasterDataDirectory md, RecordStores stores, NumberingApi numbering, Clock clock) {
        this.assets = assets; this.ledger = ledger; this.store = store; this.posting = posting; this.org = org; this.md = md; this.stores = stores; this.numbering = numbering; this.clock = clock;
    }

    @Override public String code() { return "ASSET_OPENING"; }

    @Override public String module() { return "fi"; }

    @Override public String title() { return "Fixed-asset opening register"; }

    @Override public String description() {
        return "The legacy fixed-asset register at cut-over: one MIGRATION opening journal per company code and date (Dr asset cost, Cr accumulated depreciation, balance to the migration clearing account) and the assets loaded as ACTIVE "
                + "without a capitalise posting. Useful life, residual and the book-2 block rate come from the asset-class table, which must be signed off (A-13). Cost minus accumulated depreciation must equal the written-down value. Amounts are major units.";
    }

    @Override public int order() { return 75; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("companyCode", "Company code", "A company code set up in Finance", "C100"),
                ImportColumn.req("assetNo", "Legacy asset number", "Your register's own number; kept as the asset's reference", "FA-0001"),
                ImportColumn.req("assetClass", "Asset class", "A class in the signed asset-class table", "IT-EQUIP"),
                ImportColumn.req("description", "Description", "Free text", "Laptop"),
                ImportColumn.req("acquisitionDate", "Acquisition date", "YYYY-MM-DD", "2025-04-01"),
                ImportColumn.req("postingDate", "Cut-over date", "YYYY-MM-DD; the opening journal's date", "2026-04-01"),
                ImportColumn.req("cost", "Cost", "Major units", "100000.00"),
                ImportColumn.req("accumulatedDepreciation", "Accumulated depreciation", "Major units", "30000.00"),
                ImportColumn.req("wdv", "Written-down value", "Must equal cost minus accumulated depreciation", "70000.00"),
                ImportColumn.req("costAccount", "Asset cost account", "Postable account", "110100"),
                ImportColumn.req("depreciationAccount", "Accumulated depreciation account", "Postable account", "110900"),
                ImportColumn.req("clearingAccount", "Migration clearing account", "Receives the written-down value against the other opening loads", "320100"),
                ImportColumn.opt("leaseMonths", "Lease term (months)", "Required for a class whose life basis is the shorter of lease term and useful life", ""),
                ImportColumn.opt("location", "Location / reference", "Free text", ""));
    }

    @Override public List<String> keyColumns() { return List.of("companyCode", "assetNo"); }

    @Override public String permission() { return FiMigrationPermissions.ASSET_OPENING_IMPORT; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.REVERSE; }

    @Override public boolean atomicBatch() { return true; }

    private record P(ImportRow row, String company, LocalDate acq, LocalDate cut, long cost, long acc, String costAcc, String depAcc, String clrAcc, Doc cls, long lifeMonths, long residual, String desc, String assetNo, String location) {}

    private P parse(ImportRow r, Map<String, Account> accounts) {
        int before = r.errors().size();
        String company = r.get("companyCode");
        String ccy = org.companyCurrency(company).orElse(null);
        if (ccy == null) r.error("Company code " + company + " does not exist or is inactive in the organisation structure.");
        LocalDate acq = null, cut = null;
        try { cut = ImportParse.dateBetween(r.get("postingDate"), LocalDate.of(1990, 1, 1), LocalDate.of(2100, 12, 31)); } catch (IllegalArgumentException e) { r.error("Cut-over date: " + e.getMessage()); }
        try { acq = ImportParse.dateBetween(r.get("acquisitionDate"), LocalDate.of(1950, 1, 1), cut == null ? LocalDate.of(2100, 12, 31) : cut); } catch (IllegalArgumentException e) { r.error("Acquisition date: " + e.getMessage()); }
        int mu = ccy == null ? -1 : md.currencyMinorUnits(ccy).orElse(-1);
        long cost = 0, acc = 0, wdv = 0;
        if (mu >= 0) {
            try { cost = ImportParse.nonNegativeMoney(r.get("cost"), mu); acc = ImportParse.nonNegativeMoney(r.get("accumulatedDepreciation"), mu); wdv = ImportParse.nonNegativeMoney(r.get("wdv"), mu); }
            catch (IllegalArgumentException e) { r.error(e.getMessage()); }
            if (r.errors().size() == before && cost <= 0) r.error("Cost must be positive.");
            if (r.errors().size() == before && cost - acc != wdv) r.error("The written-down value " + wdv + " is not cost " + cost + " minus accumulated depreciation " + acc + " (minor units).");
        }
        for (String k : new String[] {"costAccount", "depreciationAccount", "clearingAccount"}) {
            Account a = accounts.get(r.get(k));
            if (a == null) r.error(k + " " + r.get(k) + " does not exist.");
            else if (a.reconType() != null) r.error(k + " " + a.code() + " is an AR / AP control account.");
        }
        Doc cls = null;
        long life = 0, residual = 0;
        try {
            cls = assets.classForUse(r.get("assetClass"), cut);   // exists, active, signed (or dev flag), in force
            life = com.alphaxine.alphavyne.platform.common.records.Data.lng(cls.data(), "defaultLifeMonths");
            if ("SHORTER_OF_LEASE_AND_LIFE".equals(cls.data().get("lifeBasis"))) {
                long lease = r.opt("leaseMonths") == null ? 0 : Long.parseLong(r.get("leaseMonths"));
                if (lease <= 0) r.error("Class " + cls.number() + " uses the shorter of lease term and useful life: give the lease term in months.");
                else life = life > 0 ? Math.min(life, lease) : lease;
            }
            if (life <= 0) r.error("Class " + r.get("assetClass") + " has no useful life in the table.");
            residual = BigDecimal.valueOf(cost).multiply(BigDecimal.valueOf(com.alphaxine.alphavyne.platform.common.records.Data.lng(cls.data(), "residualBp"))).divide(BigDecimal.valueOf(10_000L), 0, RoundingMode.HALF_UP).longValueExact();
        } catch (PlatformException e) { r.error(e.getMessage()); }
        catch (NumberFormatException e) { r.error("Lease term must be a whole number of months."); }
        if (r.errors().size() == before && acc > 0 && residual > 0 && cost - acc < residual) r.warning("Written-down value is below the residual value of the class table.");
        return r.errors().size() > before ? null : new P(r, company, acq, cut, cost, acc, r.get("costAccount"), r.get("depreciationAccount"), r.get("clearingAccount"), cls, life, residual, r.get("description"), r.get("assetNo"),
                r.opt("location") == null ? "" : r.get("location"));
    }

    private Map<String, Account> accounts() { Map<String, Account> m = new HashMap<>(); store.accounts().forEach(a -> m.put(a.code(), a)); return m; }

    private OpeningBalanceRequest request(List<P> g, String sourceId, String user, String narration) {
        Map<String, long[]> byAcc = new LinkedHashMap<>();   // account -> {debit, credit}
        for (P p : g) {
            byAcc.computeIfAbsent(p.costAcc(), k -> new long[2])[0] += p.cost();
            if (p.acc() > 0) byAcc.computeIfAbsent(p.depAcc(), k -> new long[2])[1] += p.acc();
            long wdv = p.cost() - p.acc();
            if (wdv != 0) byAcc.computeIfAbsent(p.clrAcc(), k -> new long[2])[wdv > 0 ? 1 : 0] += Math.abs(wdv);
        }
        List<OpeningBalanceRequest.Line> lines = new ArrayList<>();
        byAcc.forEach((a, v) -> { long net = v[0] - v[1]; if (net != 0) lines.add(new OpeningBalanceRequest.Line(a, Math.max(net, 0), Math.max(-net, 0), null, null, "Fixed-asset opening", null)); });
        return new OpeningBalanceRequest(g.get(0).company(), g.get(0).cut(), "fi", "ASSET_OPENING", sourceId, narration, null, lines, user);
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Map<String, Account> accounts = accounts();
        List<P> ok = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ImportRow r : rows) {
            P p = parse(r, accounts);
            if (p == null) continue;
            if (!seen.add(p.company() + "|" + p.assetNo())) { r.error("Asset " + p.assetNo() + " appears twice in the file."); continue; }
            if (!stores.of("fi").list(RecordStore.Query.of(FiDocTypes.ASSET).company(p.company()).data("legacyAssetNo", p.assetNo()).limit(1)).isEmpty()) { r.error("Asset " + p.assetNo() + " was already loaded in company code " + p.company() + "."); continue; }
            ok.add(p);
        }
        for (List<P> g : OpeningSupport.group(ok, p -> p.company() + "|" + p.cut()).values()) {
            List<Draft.DraftLine> dl = new ArrayList<>();
            for (OpeningBalanceRequest.Line l : request(g, "dry", "dry", "dry").lines()) dl.add(new Draft.DraftLine(l.account(), l.debit() > 0 ? l.debit() : null, l.credit() > 0 ? l.credit() : null, l.memo()));
            if (dl.size() < 2) { g.get(0).row().error("The opening journal for " + g.get(0).company() + " on " + g.get(0).cut() + " has fewer than two lines."); continue; }
            for (String e : ledger.dryRun(new Draft(g.get(0).company(), g.get(0).cut(), EntryType.MIGRATION, EntryScope.ALL, "Fixed-asset opening", "ASSET_OPENING", dl, null))) g.get(0).row().error(e);
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        Map<String, Account> accounts = accounts();
        List<P> all = new ArrayList<>();
        for (ImportRow r : rows) all.add(parse(r, accounts));
        String user = cx.user().username();
        for (List<P> g : OpeningSupport.group(all, p -> p.company() + "|" + p.cut()).values()) {
            var res = posting.postOpening(request(g, "B" + cx.batchId() + "-" + g.get(0).company() + "-" + g.get(0).cut(), user, "Fixed-asset opening register (data migration batch " + cx.batchId() + ")"));
            for (P p : g) {
                String policy = "NEXT_MONTH".equals(assetsPolicy()) ? "NEXT_MONTH" : "ACQUISITION_MONTH";
                YearMonth start = "NEXT_MONTH".equals(policy) ? YearMonth.from(p.acq()).plusMonths(1) : YearMonth.from(p.acq());
                YearMonth last = YearMonth.from(p.cut()).minusMonths(1);
                long months = last.isBefore(start) ? 0 : ChronoUnit.MONTHS.between(start, last) + 1;
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("companyCode", p.company()); d.put("assetClass", p.cls().number()); d.put("description", p.desc()); d.put("acquisitionDate", p.acq().toString()); d.put("currency", org.companyCurrency(p.company()).orElseThrow());
                d.put("acquisitionCost", p.cost()); d.put("residualValue", p.residual()); d.put("method", "STRAIGHT_LINE"); d.put("lifeMonths", p.lifeMonths());
                d.put("method2", "DECLINING_BALANCE"); d.put("rateBp2", com.alphaxine.alphavyne.platform.common.records.Data.lng(p.cls().data(), "book2BlockRateBp"));
                d.put("accumDep", p.acc()); d.put("accumDep2", p.acc()); d.put("monthsDepreciated", Math.min(months, p.lifeMonths())); d.put("revalAdj", 0L);
                if (months > 0) d.put("depreciatedTo", last.toString());
                d.put("capitalisedDoc", res.documentId()); d.put("legacyAssetNo", p.assetNo()); d.put("location", p.location()); d.put("openingBatch", String.valueOf(cx.batchId()));
                d.put("openingNote", "Loaded by ASSET_OPENING: no capitalise posting; book-2 accumulated depreciation starts equal to book 1 until the CA supplies the tax register.");
                Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
                String no = numbering.next("FI_" + FiDocTypes.ASSET, "*", 0);
                stores.of("fi").insert(new Doc(0, FiDocTypes.ASSET, no, p.company(), "ACTIVE", null, p.acq(), org.companyCurrency(p.company()).orElseThrow(), p.cost(), d, user, at, user, at, 0));
                p.row().ref(res.companyCode() + ":" + res.documentNumber());
            }
        }
    }

    private String assetsPolicy() { return assets.depreciationStartPolicy(); }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) {
        OpeningSupport.reverse(posting, cx, rows, "Fixed-asset opening");
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        for (Doc a : stores.of("fi").list(RecordStore.Query.of(FiDocTypes.ASSET).data("openingBatch", String.valueOf(cx.batchId())).limit(20000))) {
            if (!"ACTIVE".equals(a.status())) continue;
            Map<String, Object> d = new LinkedHashMap<>(a.data()); d.put("rolledBack", true);
            stores.of("fi").update(new Doc(a.id(), a.kind(), a.number(), a.companyCode(), "DISPOSED", a.partnerId(), a.docDate(), a.currency(), a.amount(), d, a.createdBy(), a.createdAt(), cx.user().username(), at, a.version()));
        }
    }
}
