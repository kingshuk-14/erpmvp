package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;

/** Checks of the gap wave 2 Finance records. */
public final class FiW2Validators {
    private FiW2Validators() {}

    @org.springframework.stereotype.Component
    public static class ReportDefValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW2.REPORT_DEF; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            try { FiW2Service.parseSelection(Data.str(cx.data(), "accounts")); } catch (IllegalArgumentException x) { e.add(x.getMessage()); }
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class FunctionalAreaValidator implements RefValidator {
        private final RecordStores stores;
        public FunctionalAreaValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW2.FUNCTIONAL_AREA_MAP; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String from = Data.str(cx.data(), "accountFrom"), to = Data.str(cx.data(), "accountTo");
            if (FiW2Service.compare(from, to) > 0) { e.add("The first account is after the last."); return e; }
            if (cx.active()) for (Doc o : stores.of("fi").list(RecordStore.Query.of("ref." + FiW2.FUNCTIONAL_AREA_MAP).status("ACTIVE").limit(5000))) {
                if (o.number().equals(cx.code())) continue;
                if (FiW2Service.compare(from, Data.str(o.data(), "accountTo")) <= 0 && FiW2Service.compare(Data.str(o.data(), "accountFrom"), to) <= 0)
                    e.add("The accounts overlap " + o.number() + " (" + Data.str(o.data(), "accountFrom") + " to " + Data.str(o.data(), "accountTo") + ", " + Data.str(o.data(), "functionalArea") + ").");
            }
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class BankPostingRuleValidator implements RefValidator {
        private final FiBankW2Service bank;
        public BankPostingRuleValidator(FiBankW2Service bank) { this.bank = bank; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW2.BANK_POSTING_RULE; }
        @Override public List<String> validate(Ctx cx) { return bank.checkRule(cx.data()); }
    }

    @org.springframework.stereotype.Component
    public static class AssetCountValidator implements RefValidator {
        private final RecordStores stores;
        public AssetCountValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW2.ASSET_COUNT; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Doc a = stores.of("fi").find(com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET, Data.str(cx.data(), "asset")).orElse(null);
            if (a == null) { e.add("Fixed asset " + Data.str(cx.data(), "asset") + " does not exist."); return e; }
            if (!a.companyCode().equals(Data.str(cx.data(), "companyCode"))) e.add("The asset belongs to company code " + a.companyCode() + ".");
            if ("DRAFT".equals(a.status())) e.add("Asset " + a.number() + " is still a draft.");
            if (cx.active()) for (Doc o : stores.of("fi").list(RecordStore.Query.of("ref." + FiW2.ASSET_COUNT).status("ACTIVE").data("asset", a.number()).limit(5000)))
                if (!o.number().equals(cx.code()) && Data.str(cx.data(), "inventory").equals(Data.str(o.data(), "inventory"))) e.add("Asset " + a.number() + " is already counted in inventory " + Data.str(cx.data(), "inventory") + " (" + o.number() + ").");
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class EclRateValidator implements RefValidator {
        private final RecordStores stores;
        public EclRateValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW2.ECL_RATE; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            long from = Data.lng(cx.data(), "daysFrom"), to = Data.lng(cx.data(), "daysTo"), bp = Data.lng(cx.data(), "rateBp");
            if (to < from) e.add("The last day is before the first.");
            if (bp < 0 || bp > 10_000) e.add("The loss rate is between 0 and 10000 basis points.");
            if (cx.active()) for (Doc o : stores.of("fi").list(RecordStore.Query.of("ref." + FiW2.ECL_RATE).status("ACTIVE").limit(2000)))
                if (!o.number().equals(cx.code()) && Data.str(cx.data(), "companyCode").equals(Data.str(o.data(), "companyCode")) && from <= Data.lng(o.data(), "daysTo") && Data.lng(o.data(), "daysFrom") <= to)
                    e.add("The days overlap " + o.number() + " (" + Data.lng(o.data(), "daysFrom") + " to " + Data.lng(o.data(), "daysTo") + ").");
            return e;
        }
    }
}
