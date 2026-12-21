package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW4;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.RecordRules;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Wave W4 checks of Materials records: the service lines of a service entry sheet against the service master (MM-050) and the GTIN of a material extension (MM-001). Both run only while their switch is on. */
public final class MmW4Rules {
    private MmW4Rules() {}

    @Component
    public static class SesServices implements RecordRules {
        private final RecordStores stores;
        private final ConfigApi config;
        public SesServices(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

        @Override
        public List<String> validate(String module, String kind, Map<String, Object> data, Doc existing, Principal by) {
            if (!"mm".equals(module) || !MmB2Types.SES.equals(kind) || !config.bool(MmW4.CFG_SERVICE_MASTER, Data.str(data, "companyCode"))) return List.of();
            List<String> errors = new ArrayList<>();
            Doc po = stores.of("mm").find(MmDocTypes.PO, String.valueOf(Data.str(data, "po"))).orElse(null);
            Map<Long, Map<String, Object>> pl = new java.util.LinkedHashMap<>();
            if (po != null) for (Map<String, Object> l : Data.lines(po.data())) pl.put(Data.lng(l, "lineNo"), l);
            for (Map<String, Object> l : Data.lines(data)) {
                String code = Data.str(l, "service");
                long no = Data.lng(l, "poLine");
                if (code == null) { errors.add("PO line " + no + ": name the service from the service master."); continue; }
                Doc s = stores.of("mm").find("ref." + MmW4.SERVICE_MASTER, code.trim().toUpperCase()).filter(r -> "ACTIVE".equals(r.status())).orElse(null);
                if (s == null) { errors.add("PO line " + no + ": service " + code + " is not an active service of the service master."); continue; }
                String uom = Data.str(s.data(), "uom"), poUom = pl.get(no) == null ? null : Data.str(pl.get(no), "uom");
                if (uom != null && poUom != null && !uom.equals(poUom)) errors.add("PO line " + no + ": service " + code + " is in " + uom + " but the order line is in " + poUom + ".");
                if (s.data().get("maxQtyPerSheet") != null && Data.str(s.data(), "maxQtyPerSheet") != null && Qty.milli(l, "qty") > Qty.milli(s.data(), "maxQtyPerSheet"))
                    errors.add("PO line " + no + ": " + Qty.text(Qty.milli(l, "qty")) + " is more than one sheet may enter for service " + code + " (" + Qty.text(Qty.milli(s.data(), "maxQtyPerSheet")) + ").");
            }
            return errors;
        }
    }

    @Component
    public static class MaterialExtValidator implements RefValidator {
        private final RecordStores stores;
        private final ConfigApi config;
        public MaterialExtValidator(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW4.MATERIAL_EXT; }

        /** GS1 check digit: from the right, alternate weights 3 and 1 over the digits before the check digit. */
        public static boolean gtinValid(String g) {
            if (g == null || !g.matches("\\d{8}|\\d{12,14}")) return false;
            int sum = 0;
            for (int i = g.length() - 2, w = 3; i >= 0; i--, w = 4 - w) sum += (g.charAt(i) - '0') * w;
            return (10 - sum % 10) % 10 == g.charAt(g.length() - 1) - '0';
        }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (!config.bool(MmW4.CFG_MATERIAL_EXT, null)) return e;
            String gtin = Data.str(cx.data(), "gtin"), hsn = Data.str(cx.data(), "hsnSac");
            if (gtin != null) {
                if (!gtinValid(gtin)) e.add("GTIN " + gtin + " is not valid (8, 12, 13 or 14 digits with a correct check digit).");
                else for (Doc o : stores.of("mm").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + MmW4.MATERIAL_EXT).status("ACTIVE").limit(100_000)))
                    if (!o.number().equals(cx.code()) && gtin.equals(Data.str(o.data(), "gtin"))) e.add("GTIN " + gtin + " already belongs to material " + o.number() + ".");
            }
            if (hsn != null && !hsn.matches("\\d+")) e.add("The HSN or SAC code has digits only.");
            for (String k : List.of("grossWeightG", "netWeightG", "volumeMl")) if (Data.str(cx.data(), k) != null && Data.lng(cx.data(), k) < 0) e.add(k + " cannot be negative.");
            if (Data.str(cx.data(), "grossWeightG") != null && Data.str(cx.data(), "netWeightG") != null && Data.lng(cx.data(), "netWeightG") > Data.lng(cx.data(), "grossWeightG")) e.add("The net weight cannot exceed the gross weight.");
            return e;
        }
    }
}
