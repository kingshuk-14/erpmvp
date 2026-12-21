package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 4 reference-data rules of production planning. */
public final class PpW4Validators {
    private PpW4Validators() {}

    private static boolean dupe(RecordStores stores, String kind, RefValidator.Ctx cx, String... keys) {
        for (Doc o : stores.of("pp").list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(20000))) {
            if (o.number().equals(cx.code())) continue;
            boolean same = true;
            for (String k : keys) same &= java.util.Objects.equals(Data.str(o.data(), k), Data.str(cx.data(), k));
            if (same) return true;
        }
        return false;
    }

    @Component
    public static class MrpData implements RefValidator {
        private final RecordStores stores;
        public MrpData(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "pp"; }
        @Override public String kind() { return PpDocTypes.MRPDATA; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            var d = cx.data();
            if ("FIXED".equals(Data.str(d, "lotKey")) && (d.get("fixedLot") == null || Qty.milli(d.get("fixedLot")) <= 0)) e.add("Lot-sizing FIXED needs a fixed lot size.");
            if (d.get("minLot") != null && d.get("maxLot") != null && Qty.milli(d.get("minLot")) > Qty.milli(d.get("maxLot"))) e.add("The minimum lot size is above the maximum.");
            if (d.get("maxLot") != null && Qty.milli(d.get("maxLot")) <= 0) e.add("The maximum lot size must be positive.");
            for (String k : new String[] {"inhouseDays", "plannedDeliveryDays", "grProcessingDays"}) if (d.get(k) != null && Data.lng(d, k) < 0) e.add(k + " cannot be negative.");
            if (cx.active() && dupe(stores, PpDocTypes.MRPDATA, cx, "material", "plant")) e.add("Product " + Data.str(d, "material") + " already has active MRP data in plant " + Data.str(d, "plant") + ".");
            return e;
        }
    }

    @Component
    public static class WcCapacity implements RefValidator {
        private final RecordStores stores;
        public WcCapacity(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "pp"; }
        @Override public String kind() { return PpDocTypes.WC_CAPACITY; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            var d = cx.data();
            if ((d.get("shiftsPerDay") == null) != (d.get("minutesPerShift") == null)) e.add("Give both shifts per day and minutes per shift, or neither.");
            if (d.get("shiftsPerDay") != null && Data.lng(d, "shiftsPerDay") <= 0) e.add("Shifts per day must be positive.");
            if (d.get("minutesPerShift") != null && (Data.lng(d, "minutesPerShift") <= 0 || Data.lng(d, "minutesPerShift") > 1440)) e.add("Minutes per shift are 1 to 1440.");
            for (String k : new String[] {"efficiencyBp", "utilisationBp"}) if (d.get(k) != null && (Data.lng(d, k) < 0 || Data.lng(d, k) > 20_000)) e.add(k + " is 0 to 20000.");
            if (cx.active() && dupe(stores, PpDocTypes.WC_CAPACITY, cx, "workCentre", "plant")) e.add("Work centre " + Data.str(d, "workCentre") + " already has an active capacity profile in plant " + Data.str(d, "plant") + ".");
            return e;
        }
    }

    @Component
    public static class ProdVersion implements RefValidator {
        public ProdVersion() {}
        @Override public String module() { return "pp"; }
        @Override public String kind() { return PpDocTypes.PRODVERSION; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            var d = cx.data();
            if (d.get("lotFrom") != null && d.get("lotTo") != null && Qty.milli(d.get("lotFrom")) > Qty.milli(d.get("lotTo"))) e.add("Lot size from is above lot size to.");
            if (Data.str(d, "validFrom") != null && Data.str(d, "validTo") != null && LocalDate.parse(Data.str(d, "validFrom")).isAfter(LocalDate.parse(Data.str(d, "validTo")))) e.add("Valid from is after valid to.");
            if (Data.str(d, "bom") == null && Data.str(d, "routing") == null) e.add("Name a bill of material, a routing or both.");
            return e;
        }
    }
}
