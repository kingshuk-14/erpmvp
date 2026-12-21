package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * MSME fields of the vendor Finance data (A-1302): the class needs the registration number text, the number matches the configured pattern (none ships), and in BLOCK mode a payment term longer than
 * fi.ap.msme.max_days cannot be given to an MSME vendor. In WARN mode the term is allowed and the ageing shows the excess. Nothing here applies while fi.ap.msme.enabled is off.
 */
@Component
public class MsmeVendorValidator implements RefValidator {
    private final ConfigApi config;
    private final RecordStores stores;

    public MsmeVendorValidator(ConfigApi config, RecordStores stores) { this.config = config; this.stores = stores; }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return FiA1.VENDOR_FI; }

    @Override
    public List<String> validate(Ctx cx) {
        List<String> e = new ArrayList<>();
        String cls = Data.str(cx.data(), "msmeClass"), udyam = Data.str(cx.data(), "udyamNo");
        if (cls == null && udyam != null) e.add("A registration number is only for an MSME vendor: set the MSME class.");
        if (!config.bool(CFG_MSME, "*") || cls == null) return e;
        e.addAll(FiA1Validators.pattern(config, CFG_UDYAM_PATTERN, udyam, "Udyam registration number"));
        long cap = config.number(CFG_MSME_DAYS, "*");
        String term = Data.str(cx.data(), "paymentTerm");
        if (cap > 0 && term != null && "BLOCK".equalsIgnoreCase(config.string(CFG_MSME_MODE, "*"))) {
            Doc t = stores.of("fi").find("ref." + FiA1.PAYMENT_TERM, term).orElse(null);
            if (t != null && Data.lng(t.data(), "netDays") > cap) e.add("Payment term " + term + " (" + Data.lng(t.data(), "netDays") + " days) is longer than the MSME limit of " + cap + " days (" + CFG_MSME_MODE + " = BLOCK).");
        }
        return e;
    }
}
