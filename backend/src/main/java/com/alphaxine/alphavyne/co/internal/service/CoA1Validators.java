package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Business rules of the wave A1 Controlling reference kinds. Nothing here is a statutory value. */
public final class CoA1Validators {
    private CoA1Validators() {}

    static void dates(Map<String, Object> d, List<String> e) {
        LocalDate from = null, to = null;
        try { from = Data.str(d, "validFrom") == null ? null : LocalDate.parse(Data.str(d, "validFrom")); to = Data.str(d, "validTo") == null ? null : LocalDate.parse(Data.str(d, "validTo")); }
        catch (DateTimeParseException x) { e.add("A validity date is not a valid date (use YYYY-MM-DD)."); return; }
        if (from != null && to != null && to.isBefore(from)) e.add("Valid to is before valid from.");
    }

    @Component
    public static class CostElementValidator implements RefValidator {
        private static final Pattern GL = Pattern.compile("[1-5][0-9]{5}");
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoA1.COST_ELEMENT; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(); dates(cx.data(), e);
            String gl = Data.str(cx.data(), "glAccount"), cat = Data.str(cx.data(), "category");
            if (gl != null && !GL.matcher(gl).matches()) e.add("The ledger account must be six digits.");
            if (gl != null && !"PRIMARY".equals(cat)) e.add("Only a primary cost element mirrors a ledger account; a secondary element has none.");
            return e;
        }
    }

    @Component
    public static class ProfitCentreValidator implements RefValidator {
        private final RecordStores stores;
        public ProfitCentreValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoA1.PC_ATTR; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(); dates(cx.data(), e);
            String seg = Data.str(cx.data(), "segment");
            if (seg != null && stores.of("co").find("ref." + CoA1.PC_SEGMENT, seg.trim().toUpperCase()).filter(d -> "ACTIVE".equals(d.status())).isEmpty()) e.add("Segment " + seg + " is not defined or is inactive.");
            return e;
        }
    }

    @Component
    public static class ProfitCentreAssignmentValidator implements RefValidator {
        private final RecordStores stores;
        public ProfitCentreAssignmentValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoA1.PC_ASSIGNMENT; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(); dates(cx.data(), e);
            String pc = Data.str(cx.data(), "profitCentre");
            if (pc != null && stores.of("co").find("ref." + CoA1.PC_ATTR, pc.trim().toUpperCase()).filter(d -> "ACTIVE".equals(d.status())).isEmpty()) e.add("Profit centre " + pc + " is not defined or is inactive in the profit centre master.");
            if (!e.isEmpty() || !cx.active()) return e;
            // two active rules of one object may not overlap in time
            LocalDate from = LocalDate.parse(Data.str(cx.data(), "validFrom")), to = Data.str(cx.data(), "validTo") == null ? LocalDate.MAX : LocalDate.parse(Data.str(cx.data(), "validTo"));
            for (Doc o : stores.of("co").list(RecordStore.Query.of("ref." + CoA1.PC_ASSIGNMENT).status("ACTIVE").data("objectId", Data.str(cx.data(), "objectId")).limit(200))) {
                if (o.number().equals(cx.code()) || !Data.str(cx.data(), "objectType").equals(Data.str(o.data(), "objectType"))) continue;
                LocalDate f2 = LocalDate.parse(Data.str(o.data(), "validFrom")), t2 = Data.str(o.data(), "validTo") == null ? LocalDate.MAX : LocalDate.parse(Data.str(o.data(), "validTo"));
                if (!from.isAfter(t2) && !f2.isAfter(to)) e.add("The rule " + o.number() + " already assigns this object to a profit centre in an overlapping period.");
            }
            return e;
        }
    }

    @Component
    public static class PeriodLockValidator implements RefValidator {
        private final RecordStores stores;
        public PeriodLockValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoA1.PERIOD_LOCK; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            try { YearMonth.parse(Data.str(cx.data(), "period")); } catch (DateTimeParseException | NullPointerException x) { e.add("The period must look like 2026-04."); return e; }
            if (cx.active()) for (Doc o : stores.of("co").list(RecordStore.Query.of("ref." + CoA1.PERIOD_LOCK).status("ACTIVE").data("period", Data.str(cx.data(), "period")).limit(500)))
                if (!o.number().equals(cx.code()) && Data.str(cx.data(), "companyCode").equals(Data.str(o.data(), "companyCode")) && Data.str(cx.data(), "version").equals(Data.str(o.data(), "version"))) e.add("The period is already locked by " + o.number() + ".");
            return e;
        }
    }

    @Component
    public static class CostCentreMasterValidator implements RefValidator {
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.CC_ASSIGNMENT; }
        @Override public List<String> validate(Ctx cx) { List<String> e = new ArrayList<>(); dates(cx.data(), e); return e; }
    }
}
