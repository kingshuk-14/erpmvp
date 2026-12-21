package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Business rules of the GST reference kinds (A-1303): what field typing cannot say. Nothing here is a rate or a statutory list: the checks are structural (dates, state prefix of a GSTIN, existence). */
public final class GstValidators {
    private GstValidators() {}

    static final Pattern PRIORITY_OK = Pattern.compile("[0-9]{1,6}");

    static void dates(Map<String, Object> d, List<String> e) {
        try {
            String f = Data.str(d, "validFrom"), t = Data.str(d, "validTo");
            if (f != null && t != null && LocalDate.parse(t).isBefore(LocalDate.parse(f))) e.add("Valid to may not be before valid from.");
        } catch (RuntimeException x) { e.add("Dates must be YYYY-MM-DD."); }
    }

    /** The GSTIN of a registration or party: well formed (the configured checks) and starting with the state's code. */
    static void gstin(String gstin, String state, List<String> e) {
        if (gstin == null) return;
        String p = IdentifierChecks.gstinProblem(gstin);
        if (p != null) e.add(p);
        else if (state != null && !gstin.startsWith(state)) e.add("The GSTIN starts with " + gstin.substring(0, 2) + " but the state is " + state + ".");
    }

    abstract static class Base implements RefValidator {
        final RecordStores stores;
        Base(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        boolean exists(String kind, String code) { return code == null || stores.of("fi").find("ref." + kind, code.trim().toUpperCase(java.util.Locale.ROOT)).isPresent(); }
    }

    @Component
    public static class Registration extends Base {
        public Registration(RecordStores s) { super(s); }
        @Override public String kind() { return FiGst.GST_REGISTRATION; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            dates(cx.data(), e);
            gstin(Data.str(cx.data(), "gstin"), Data.str(cx.data(), "stateCode"), e);
            return e;
        }
    }

    @Component
    public static class Party extends Base {
        private final MasterDataDirectory md;
        public Party(RecordStores s, MasterDataDirectory md) { super(s); this.md = md; }
        @Override public String kind() { return FiGst.GST_PARTY; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (!md.businessPartnerExists(cx.code())) e.add("The code must be an existing business partner number; " + cx.code() + " does not exist.");
            gstin(Data.str(cx.data(), "gstin"), Data.str(cx.data(), "stateCode"), e);
            return e;
        }
    }

    @Component
    public static class HsnTax extends Base {
        public HsnTax(RecordStores s) { super(s); }
        @Override public String kind() { return FiGst.GST_HSN_TAX; }
        @Override public List<String> validate(Ctx cx) { List<String> e = new ArrayList<>(); dates(cx.data(), e); return e; }
    }

    @Component
    public static class Item extends Base {
        private final MasterDataDirectory md;
        public Item(RecordStores s, MasterDataDirectory md) { super(s); this.md = md; }
        @Override public String kind() { return FiGst.GST_ITEM; }
        @Override public List<String> validate(Ctx cx) { return List.of(); }
    }

    @Component
    public static class PosRule extends Base {
        public PosRule(RecordStores s) { super(s); }
        @Override public String kind() { return FiGst.GST_POS_RULE; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            dates(cx.data(), e);
            if (Data.lng(cx.data(), "priority") < 0) e.add("Priority may not be negative.");
            boolean fixed = FiGst.B_FIXED.equals(Data.str(cx.data(), "placeBasis"));
            if (fixed && Data.str(cx.data(), "fixedState") == null) e.add("A FIXED place of supply needs the state.");
            if (!fixed && Data.str(cx.data(), "fixedState") != null) e.add("A state is only for a FIXED place of supply.");
            return e;
        }
    }

    @Component
    public static class RcmRule extends Base {
        public RcmRule(RecordStores s) { super(s); }
        @Override public String kind() { return FiGst.GST_RCM_RULE; }
        @Override public List<String> validate(Ctx cx) { List<String> e = new ArrayList<>(); dates(cx.data(), e); return e; }
    }

    @Component
    public static class ItcRule extends Base {
        public ItcRule(RecordStores s) { super(s); }
        @Override public String kind() { return FiGst.GST_ITC_RULE; }
        @Override public List<String> validate(Ctx cx) { List<String> e = new ArrayList<>(); dates(cx.data(), e); if (Data.lng(cx.data(), "priority") < 0) e.add("Priority may not be negative."); return e; }
    }
}
