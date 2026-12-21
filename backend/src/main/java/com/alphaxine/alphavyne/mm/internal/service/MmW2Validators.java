package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.TaxIdValidator;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.springframework.stereotype.Component;

/** Wave W2 checks of Materials reference records. */
public final class MmW2Validators {
    private MmW2Validators() {}

    /** MM-012: PAN and GSTIN of a vendor, checked only while mm.vendor_tax.validate is on. The PAN uses the platform check (holder letters are configuration); the GSTIN pattern is the company's own setting, none is shipped. */
    @Component
    public static class VendorTaxValidator implements RefValidator {
        private final ConfigApi config;
        private final TaxIdValidator taxIds;
        private com.alphaxine.alphavyne.platform.common.records.RecordStores stores;
        public VendorTaxValidator(ConfigApi config, TaxIdValidator taxIds) { this.config = config; this.taxIds = taxIds; }
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setStores(com.alphaxine.alphavyne.platform.common.records.RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW1.VENDOR_TAX; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (config.bool(MmW2.CFG_DUP_VENDOR, null) && stores != null && Data.str(cx.data(), "panText") != null && !Data.str(cx.data(), "panText").isBlank()) {
                String mine = Data.str(cx.data(), "panText").trim().toUpperCase();
                for (var o : stores.of("mm").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + MmW1.VENDOR_TAX).status("ACTIVE").limit(100_000)))
                    if (!o.number().equals(cx.code()) && Data.str(o.data(), "panText") != null && Data.str(o.data(), "panText").trim().toUpperCase().equals(mine)) e.add("PAN " + mine + " is already held by vendor " + o.number() + " (configuration " + MmW2.CFG_DUP_VENDOR + ").");
            }
            if (!config.bool(MmW2.CFG_TAXID_VALIDATE, null)) return e;
            String pan = Data.str(cx.data(), "panText"), gstin = Data.str(cx.data(), "gstinText");
            if (pan != null && !pan.isBlank()) { String problem = taxIds.panProblem(pan.trim()); if (problem != null) e.add("PAN: " + problem); }
            String pattern = config.string(MmW2.CFG_GSTIN_PATTERN, null);
            if (gstin != null && !gstin.isBlank() && pattern != null && !pattern.isBlank()) {
                try { if (!Pattern.compile(pattern).matcher(gstin.trim().toUpperCase()).matches()) e.add("GSTIN " + gstin + " does not match the pattern the company configured (" + MmW2.CFG_GSTIN_PATTERN + ")."); }
                catch (PatternSyntaxException ex) { e.add("The configured GSTIN pattern is not a valid expression (" + MmW2.CFG_GSTIN_PATTERN + ")."); }
            }
            return e;
        }
    }
}
