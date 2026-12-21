package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 4 reference-data rules of the quality module. */
public final class QmW4Validators {
    private QmW4Validators() {}

    @Component
    public static class MasterChar implements RefValidator {
        public MasterChar() {}
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.MASTERCHAR; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            boolean quant = "QUANTITATIVE".equals(Data.str(cx.data(), "type"));
            Object lo = cx.data().get("lower"), up = cx.data().get("upper");
            if (quant && lo == null && up == null) e.add("A quantitative characteristic needs a lower or an upper limit.");
            if (!quant && (lo != null || up != null)) e.add("A qualitative characteristic has no limits.");
            if (lo != null && up != null && Qty.milli(lo) > Qty.milli(up)) e.add("The lower limit is above the upper limit.");
            if (cx.data().get("decimals") != null && (Data.lng(cx.data(), "decimals") < 0 || Data.lng(cx.data(), "decimals") > 6)) e.add("Decimals are 0 to 6.");
            if (cx.previous() != null && cx.data().get("revision") != null && Data.lng(cx.data(), "revision") < (cx.previous().get("revision") == null ? 0 : Data.lng(cx.previous(), "revision"))) e.add("The revision cannot go down.");
            return e;
        }
    }

    @Component
    public static class Catalog implements RefValidator {
        public Catalog() {}
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.CATALOG; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String t = Data.str(cx.data(), "catalogType");
            if ("DEFECT".equals(t) && Data.str(cx.data(), "defectClass") == null) e.add("A defect code needs its class.");
            if (!"DEFECT".equals(t) && Data.str(cx.data(), "defectClass") != null) e.add("Only a defect code has a class.");
            if ("USAGE_DECISION".equals(t) && Data.str(cx.data(), "outcome") == null) e.add("A usage decision code needs its outcome.");
            if (!"USAGE_DECISION".equals(t) && Data.str(cx.data(), "outcome") != null) e.add("Only a usage decision code has an outcome.");
            return e;
        }
    }

    /** A material belongs to one product family. */
    @Component
    public static class FamilyItem implements RefValidator {
        private final RecordStores stores;
        public FamilyItem(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.FAMILY_ITEM; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (!cx.active()) return e;
            String m = Data.str(cx.data(), "material");
            for (Doc o : stores.of("qm").list(RecordStore.Query.of("ref." + QmDocTypes.FAMILY_ITEM).status("ACTIVE").limit(10000)))
                if (!o.number().equals(cx.code()) && m.equals(Data.str(o.data(), "material"))) e.add("Material " + m + " already belongs to product family " + Data.str(o.data(), "family") + " (" + o.number() + ").");
            return e;
        }
    }
}
