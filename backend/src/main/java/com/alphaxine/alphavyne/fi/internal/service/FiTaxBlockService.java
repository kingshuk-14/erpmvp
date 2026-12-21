package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.AreaDepreciation;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-107 income-tax block depreciation workings, driven only by configuration (FI_TAX_BLOCK: classes, rate, the days limit and reduced share for additions used for a short time, an additional depreciation share).
 * Per block and year: opening written-down value (the previous commit, or a keyed opening), additions of the year (full and short-use), sales of the year (proceeds of retirements and disposals), depreciation,
 * additional depreciation and closing value; when sales exceed the block a capital gain is shown and the closing value is zero. Nothing is posted (book 2 never posts to the ledger, approval A-13). A block that
 * is not signed off is refused unless fi.asset.allow_unsigned_rates is true. Off by default (fi.asset.taxblock.enabled). The tax year is the company's fiscal year.
 */
@Service
public class FiTaxBlockService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final LedgerStore ledger;
    private final Clock clock;

    public FiTaxBlockService(RecordStores stores, ConfigApi config, LedgerStore ledger, Clock clock) { this.stores = stores; this.config = config; this.ledger = ledger; this.clock = clock; }

    private RecordStore st() { return stores.of("fi"); }

    public static String yearCode(String block, long year) { return block + "_" + year; }

    private Doc block(String company, String code, LocalDate fyEnd) {
        if (!config.bool(FiW3Assets.CFG_TAXBLOCK, company)) throw new PlatformException.Conflict("The income-tax block workings are switched off (" + FiW3Assets.CFG_TAXBLOCK + ").");
        Doc b = W3.ref(stores, FiW3Assets.TAX_BLOCK, code);
        if (b == null || !"ACTIVE".equals(b.status())) throw new PlatformException.Invalid("Tax block " + code + " does not exist or is switched off.");
        if (!company.equals(Data.str(b.data(), "companyCode"))) throw new PlatformException.Invalid("Tax block " + code + " belongs to company code " + Data.str(b.data(), "companyCode") + ".");
        if (!W3.inForce(b, fyEnd)) throw new PlatformException.Conflict("Tax block " + code + " is not in force on " + fyEnd + ".");
        if (!W3.signed(b) && !config.bool(FiConfigKeys.ALLOW_UNSIGNED_RATES, company))
            throw new PlatformException.Conflict("The tax block " + code + " is not signed off: it needs the name, membership number and date of the signing accountant (approval A-13); " + FiConfigKeys.ALLOW_UNSIGNED_RATES + " stays false outside dev and demo.");
        return b;
    }

    public Map<String, Object> compute(String company, String blockCode, long year) {
        Company co = ledger.company(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
        LocalDate from = FiscalCalendar.firstDay((int) year, co.fyStartMonth()), to = FiscalCalendar.lastDay((int) year, co.fyStartMonth());
        Doc b = block(company, blockCode, to);
        long rate = Data.lng(b.data(), "rateBp"), limit = Data.lng(b.data(), "shortUseDays"), factor = b.data().get("shortUseFactorBp") == null ? 10_000 : Data.lng(b.data(), "shortUseFactorBp");
        long addl = Data.lng(b.data(), "additionalDepBp"), addlFactor = b.data().get("additionalShortFactorBp") == null ? 10_000 : Data.lng(b.data(), "additionalShortFactorBp");
        List<String> classes = new ArrayList<>();
        for (String c : Data.str(b.data(), "assetClasses").split(",")) if (!c.isBlank()) classes.add(c.trim());
        List<String> notes = new ArrayList<>();
        long opening;
        Doc keyed = W3.ref(stores, FiW3Assets.TAX_BLOCK_YEAR, yearCode(blockCode, year));
        Doc prev = W3.ref(stores, FiW3Assets.TAX_BLOCK_YEAR, yearCode(blockCode, year - 1));
        if (keyed != null) opening = Data.lng(keyed.data(), "opening");
        else if (prev != null && prev.data().get("closing") != null) opening = Data.lng(prev.data(), "closing");
        else { opening = 0; notes.add("No opening written-down value for " + year + " (neither a saved year " + (year - 1) + " nor a keyed opening): it is taken as zero."); }
        long fullAdd = 0, shortAdd = 0, sales = 0;
        List<Map<String, Object>> additions = new ArrayList<>(), saleRows = new ArrayList<>();
        for (Doc a : st().list(RecordStore.Query.of(FiDocTypes.ASSET).company(company).limit(50000))) {
            if ("DRAFT".equals(a.status()) || !classes.contains(Data.str(a.data(), "assetClass"))) continue;
            LocalDate acq = LocalDate.parse(Data.str(a.data(), "acquisitionDate"));
            if (!acq.isBefore(from) && !acq.isAfter(to)) {
                long cost = Data.lng(a.data(), "acquisitionCost");
                long days = ChronoUnit.DAYS.between(acq, to) + 1;
                boolean shortUse = limit > 0 && days < limit;
                if (shortUse) shortAdd += cost; else fullAdd += cost;
                additions.add(Data.mapOf("asset", a.number(), "acquired", acq.toString(), "cost", cost, "daysUsed", days, "shortUse", shortUse));
            }
            List<Map<String, Object>> rets = W3.list(a.data(), "retirements");
            for (Map<String, Object> r : rets) {
                LocalDate d = LocalDate.parse(Data.str(r, "date"));
                if (!d.isBefore(from) && !d.isAfter(to)) { sales += Data.lng(r, "proceeds"); saleRows.add(Data.mapOf("asset", a.number(), "date", d.toString(), "proceeds", Data.lng(r, "proceeds"), "document", Data.str(r, "document"))); }
            }
            if (rets.isEmpty() && "DISPOSED".equals(a.status()) && Data.str(a.data(), "disposalDate") != null) {
                LocalDate d = LocalDate.parse(Data.str(a.data(), "disposalDate"));
                if (!d.isBefore(from) && !d.isAfter(to)) { sales += Data.lng(a.data(), "disposalProceeds"); saleRows.add(Data.mapOf("asset", a.number(), "date", d.toString(), "proceeds", Data.lng(a.data(), "disposalProceeds"), "document", "disposal")); }
            }
        }
        long pool = opening + fullAdd - sales;
        long shortEff = shortAdd + Math.min(pool, 0);
        long w = pool + shortAdd;
        long gain = 0, dep = 0, addDep = 0, closing;
        if (w <= 0) { gain = -w; closing = 0; }
        else {
            long base = Math.max(pool, 0);
            dep = AreaDepreciation.share(base, rate) + AreaDepreciation.share(Math.max(shortEff, 0), rate * factor / 10_000);
            if (addl > 0) addDep = AreaDepreciation.share(fullAdd, addl) + AreaDepreciation.share(shortAdd, addl * addlFactor / 10_000);
            if (dep + addDep > w) { addDep = Math.max(0, w - dep); dep = Math.min(dep, w); notes.add("Depreciation was limited to the written-down value of the block."); }
            closing = w - dep - addDep;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", company); out.put("block", blockCode); out.put("year", year); out.put("from", from.toString()); out.put("to", to.toString());
        out.put("opening", opening); out.put("additionsFull", fullAdd); out.put("additionsShortUse", shortAdd); out.put("sales", sales); out.put("depreciation", dep); out.put("additionalDepreciation", addDep);
        out.put("capitalGain", gain); out.put("closing", closing); out.put("additions", additions); out.put("saleRows", saleRows); out.put("notes", notes);
        out.put("note", "Workings from the configured block rules, never posted to the ledger. A chartered accountant must check them before use (approval A-13).");
        return out;
    }

    /** Saves the workings of a year so that the closing value becomes the next year's opening. A year is saved once. */
    public Map<String, Object> commit(String company, String blockCode, long year, String actor) {
        Map<String, Object> w = compute(company, blockCode, year);
        String code = yearCode(blockCode, year);
        Doc cur = W3.ref(stores, FiW3Assets.TAX_BLOCK_YEAR, code);
        if (cur != null && cur.data().get("closing") != null) throw new PlatformException.Conflict("Tax block " + blockCode + " is already saved for " + year + ".");
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("block", blockCode); d.put("companyCode", company); d.put("year", year); d.put("opening", w.get("opening")); d.put("closing", w.get("closing")); d.put("depreciation", Data.lng(w, "depreciation") + Data.lng(w, "additionalDepreciation")); d.put("capitalGain", w.get("capitalGain"));
        java.time.Instant now = clock.instant();
        if (cur == null) st().insert(new Doc(0, "ref." + FiW3Assets.TAX_BLOCK_YEAR, code, company, "ACTIVE", null, null, null, 0, d, actor, now, actor, now, 0));
        else W3.update(st(), W3.replaceData(cur, d, actor, now));
        return w;
    }
}
