package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Business rules of the wave B1 Controlling reference kinds. */
public final class CoB1Validators {
    private CoB1Validators() {}

    @Component
    public static class ActivityTypeValidator implements RefValidator {
        private final RecordStores stores;
        public ActivityTypeValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoB1.ACTIVITY_TYPE; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            CoA1Validators.dates(cx.data(), e);
            String m = Data.str(cx.data(), "method");
            if ("MANUAL".equals(m) && Data.lng(cx.data(), "pricePerHour") <= 0) e.add("A MANUAL activity type needs a price per hour above zero.");
            if ("PLAN".equals(m)) {
                if (Data.lng(cx.data(), "planYear") < 2000) e.add("A PLAN activity type needs the plan year (for example 2027).");
                if (Data.lng(cx.data(), "planHours") <= 0) e.add("A PLAN activity type needs the planned hours above zero.");
                if (Data.lng(cx.data(), "pricePerHour") != 0) e.add("A PLAN activity type computes its price; leave the price per hour empty.");
            }
            if (!e.isEmpty() || !cx.active()) return e;
            LocalDate from = LocalDate.parse(Data.str(cx.data(), "validFrom")), to = Data.str(cx.data(), "validTo") == null ? LocalDate.MAX : LocalDate.parse(Data.str(cx.data(), "validTo"));
            for (Doc o : stores.of("co").list(RecordStore.Query.of("ref." + CoB1.ACTIVITY_TYPE).status("ACTIVE").limit(10000))) {
                if (o.number().equals(cx.code())) continue;
                if (!Data.str(cx.data(), "activityType").equalsIgnoreCase(Data.str(o.data(), "activityType")) || !Data.str(cx.data(), "costCentre").equals(Data.str(o.data(), "costCentre"))) continue;
                String c1 = Data.str(cx.data(), "companyCode"), c2 = Data.str(o.data(), "companyCode");
                if (c1 != null && c2 != null && !c1.equals(c2)) continue;
                LocalDate of = LocalDate.parse(Data.str(o.data(), "validFrom")), ot = Data.str(o.data(), "validTo") == null ? LocalDate.MAX : LocalDate.parse(Data.str(o.data(), "validTo"));
                if (!from.isAfter(ot) && !of.isAfter(to)) e.add("The validity overlaps activity price " + o.number() + " of the same type and cost centre.");
            }
            return e;
        }
    }

    @Component
    public static class CeGroupValidator implements RefValidator {
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoB1.CE_GROUP; }
        @Override public List<String> validate(Ctx cx) {
            String p = CoReportsB1Service.validateMembers(Data.str(cx.data(), "members"));
            List<String> e = new ArrayList<>();
            if (p != null) e.add(p);
            return e;
        }
    }

    @Component
    public static class ReportDefValidator implements RefValidator {
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoB1.REPORT_DEF; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            long f = cx.data().get("fromMonth") == null ? 1 : Data.lng(cx.data(), "fromMonth"), t = cx.data().get("toMonth") == null ? 12 : Data.lng(cx.data(), "toMonth");
            if (f < 1 || t > 12 || f > t) e.add("The months must satisfy 1 <= from <= to <= 12.");
            if (Data.str(cx.data(), "groups") == null || Data.str(cx.data(), "groups").isBlank()) e.add("Name at least one cost element group.");
            return e;
        }
    }
}
