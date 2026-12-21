package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Checks of the gap wave 3 fixed-asset configuration records. */
public final class FiW3AssetValidators {
    private FiW3AssetValidators() {}

    private static boolean bp(long v) { return v >= 0 && v <= 10_000; }


    static void dateOrder(java.util.Map<String, Object> data, List<String> e) {
        String f = Data.str(data, "effectiveFrom"), t = Data.str(data, "effectiveTo");
        if (f != null && t != null && LocalDate.parse(t).isBefore(LocalDate.parse(f))) e.add("The end date is before the start date.");
    }

    @Component
    public static class DepAreaValidator implements RefValidator {
        private final RecordStores stores;
        public DepAreaValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.DEP_AREA; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (cx.code().length() > 9) e.add("An area code has at most 9 characters (it is part of the code of the asset values).");
            String ledger = Data.str(cx.data(), "ledger"), parent = Data.str(cx.data(), "derivedFrom"), type = Data.str(cx.data(), "areaType");
            if (ledger != null && "TAX".equals(type)) e.add("An income-tax area never posts to a ledger (approval A-13).");
            if (ledger != null) {
                Doc l = W3.ref(stores, "FI_LEDGER", ledger);
                if (l == null || !"ACTIVE".equals(l.status())) e.add("Ledger " + ledger + " does not exist or is switched off.");
                else if (!"NON_LEADING".equals(Data.str(l.data(), "ledgerType"))) e.add("Ledger " + ledger + " is the leading ledger: the leading ledger takes the depreciation of the asset run, not of an area.");
            }
            if (parent != null) {
                if (parent.equals(cx.code())) e.add("An area cannot be derived from itself.");
                Doc p = W3.ref(stores, FiW3Assets.DEP_AREA, parent);
                if (p == null) e.add("Parent area " + parent + " does not exist.");
                else if (Data.str(p.data(), "derivedFrom") != null) e.add("Parent area " + parent + " is itself derived: derive from an area with its own rules.");
                long pct = Data.lng(cx.data(), "derivedPercentBp");
                if (pct < 1 || pct > 10_000) e.add("A derived area needs its share of the parent between 1 and 10000 basis points.");
            }
            return e;
        }
    }

    @Component
    public static class DepRuleValidator implements RefValidator {
        private final RecordStores stores;
        public DepRuleValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.DEP_RULE; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String area = Data.str(cx.data(), "area"), cls = Data.str(cx.data(), "assetClass");
            if (W3.ref(stores, FiW3Assets.DEP_AREA, area) == null) e.add("Depreciation area " + area + " does not exist.");
            else if (Data.str(W3.ref(stores, FiW3Assets.DEP_AREA, area).data(), "derivedFrom") != null) e.add("Area " + area + " is derived: it takes its depreciation from its parent and has no rules.");
            if (W3.ref(stores, "ASSET_CLASS", cls) == null) e.add("Asset class " + cls + " does not exist.");
            Doc m = W3.ref(stores, FiW3Assets.DEP_METHOD, Data.str(cx.data(), "method"));
            if (m == null) e.add("Method " + Data.str(cx.data(), "method") + " does not exist.");
            else {
                String base = Data.str(m.data(), "baseMethod");
                if ("STRAIGHT_LINE".equals(base) && Data.lng(cx.data(), "lifeMonths") <= 0) e.add("A straight-line rule needs a useful life in months.");
                if ("WDV".equals(base) && (Data.lng(cx.data(), "rateBp") < 1 || Data.lng(cx.data(), "rateBp") > 10_000)) e.add("A written-down-value rule needs a rate between 1 and 10000 basis points.");
            }
            if (!bp(Data.lng(cx.data(), "residualBp"))) e.add("The residual value is between 0 and 10000 basis points of cost.");
            dateOrder(cx.data(), e);
            if (e.isEmpty() && cx.active()) {
                String f = Data.str(cx.data(), "effectiveFrom") == null ? "0000-01-01" : Data.str(cx.data(), "effectiveFrom"), t = Data.str(cx.data(), "effectiveTo") == null ? "9999-12-31" : Data.str(cx.data(), "effectiveTo");
                for (Doc o : stores.of("fi").list(RecordStore.Query.of("ref." + FiW3Assets.DEP_RULE).status("ACTIVE").limit(20000))) {
                    if (o.number().equals(cx.code()) || !area.equals(Data.str(o.data(), "area")) || !cls.equals(Data.str(o.data(), "assetClass"))) continue;
                    String of = Data.str(o.data(), "effectiveFrom") == null ? "0000-01-01" : Data.str(o.data(), "effectiveFrom"), ot = Data.str(o.data(), "effectiveTo") == null ? "9999-12-31" : Data.str(o.data(), "effectiveTo");
                    if (f.compareTo(ot) <= 0 && of.compareTo(t) <= 0) e.add("The dates overlap rule " + o.number() + " for the same area and class.");
                }
            }
            return e;
        }
    }

    @Component
    public static class AssetAreaValidator implements RefValidator {
        private final RecordStores stores;
        public AssetAreaValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.ASSET_AREA; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String asset = Data.str(cx.data(), "asset"), area = Data.str(cx.data(), "area");
            Doc a = stores.of("fi").find(FiDocTypes.ASSET, asset).orElse(null);
            if (a == null) e.add("Asset " + asset + " does not exist.");
            else if (!a.companyCode().equals(Data.str(cx.data(), "companyCode"))) e.add("The asset belongs to company code " + a.companyCode() + ".");
            if (W3.ref(stores, FiW3Assets.DEP_AREA, area) == null) e.add("Depreciation area " + area + " does not exist.");
            if (!cx.code().equals(FiAssetAreaService.valueCode(asset, area))) e.add("The code must be " + FiAssetAreaService.valueCode(asset, area) + " (asset, underscore, area).");
            for (String f : new String[] {"accum", "months", "unitsTotal", "unitsDone"}) if (Data.lng(cx.data(), f) < 0) e.add(f + " cannot be negative.");
            return e;
        }
    }

    @Component
    public static class TaxBlockValidator implements RefValidator {
        private final RecordStores stores;
        public TaxBlockValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.TAX_BLOCK; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (cx.code().length() > 14) e.add("A block code has at most 14 characters (it is part of the code of its yearly workings).");
            List<String> classes = new ArrayList<>();
            for (String c : Data.str(cx.data(), "assetClasses").split(",")) {
                if (c.isBlank()) continue;
                classes.add(c.trim());
                if (W3.ref(stores, "ASSET_CLASS", c.trim()) == null) e.add("Asset class " + c.trim() + " does not exist.");
            }
            if (classes.isEmpty()) e.add("Name at least one asset class.");
            long rate = Data.lng(cx.data(), "rateBp");
            if (rate < 1 || rate > 10_000) e.add("The block rate is between 1 and 10000 basis points.");
            for (String f : new String[] {"shortUseFactorBp", "additionalDepBp", "additionalShortFactorBp"}) if (!bp(Data.lng(cx.data(), f))) e.add(f + " is between 0 and 10000 basis points.");
            if (Data.lng(cx.data(), "shortUseDays") < 0) e.add("The days limit cannot be negative.");
            dateOrder(cx.data(), e);
            if (e.isEmpty() && cx.active()) for (Doc o : stores.of("fi").list(RecordStore.Query.of("ref." + FiW3Assets.TAX_BLOCK).status("ACTIVE").limit(5000))) {
                if (o.number().equals(cx.code()) || !String.valueOf(Data.str(o.data(), "companyCode")).equals(Data.str(cx.data(), "companyCode"))) continue;
                for (String c : Data.str(o.data(), "assetClasses").split(",")) if (classes.contains(c.trim())) e.add("Class " + c.trim() + " is already in block " + o.number() + ": a class belongs to one block.");
            }
            return e;
        }
    }

    @Component
    public static class TaxBlockYearValidator implements RefValidator {
        private final RecordStores stores;
        public TaxBlockYearValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.TAX_BLOCK_YEAR; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String b = Data.str(cx.data(), "block");
            if (W3.ref(stores, FiW3Assets.TAX_BLOCK, b) == null) e.add("Tax block " + b + " does not exist.");
            if (!cx.code().equals(FiTaxBlockService.yearCode(b, Data.lng(cx.data(), "year")))) e.add("The code must be " + FiTaxBlockService.yearCode(b, Data.lng(cx.data(), "year")) + " (block, underscore, year).");
            if (Data.lng(cx.data(), "opening") < 0) e.add("The opening value cannot be negative.");
            return e;
        }
    }

    @Component
    public static class LeaseRateValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.LEASE_RATE; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            long r = Data.lng(cx.data(), "annualRateBp");
            if (r < 1 || r > 100_000) e.add("The annual rate is between 1 and 100000 basis points.");
            dateOrder(cx.data(), e);
            return e;
        }
    }
}
