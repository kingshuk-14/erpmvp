package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Vendor bank master with four-eyes change control (A-1302). While {@code fi.ap.vendorbank.four_eyes} is on, a bank record changes only through a VENDOR_BANK_CHANGE request that a SECOND person
 * applies; the apply stamps who verified it and when, who asked, the change request, and a payment hold of {@code fi.ap.vendorbank.hold_days} (see {@link PayablesControls#bankBlock}). The reference
 * service audits every change with its source. A record created by import is unverified until a second person applies a change request for it.
 */
public final class VendorBankService {
    private VendorBankService() {}

    static final Pattern ACCOUNT = Pattern.compile("[A-Za-z0-9-]{4,34}");
    static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_\\-]{0,19}");
    static final List<String> SYSTEM_FIELDS = List.of("verifiedBy", "verifiedAt", "changedBy", "changedAt", "heldUntil", "changeRequest");
    static final List<String> DETAIL_FIELDS = List.of("accountName", "accountNumber", "ifsc", "swift", "bankName", "branch", "currency");

    @Component
    public static class Validator implements RefValidator {
        private final ConfigApi config; private final MasterDataDirectory md;
        public Validator(ConfigApi config, MasterDataDirectory md) { this.config = config; this.md = md; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return VENDOR_BANK; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            String vendor = Data.str(d, "vendor");
            if (vendor == null || !md.businessPartnerExists(vendor) || !md.businessPartnerHasRole(vendor, "VENDOR")) e.add("Business partner " + vendor + " does not exist or is not a vendor.");
            String acc = Data.str(d, "accountNumber");
            if (acc == null || !ACCOUNT.matcher(acc).matches()) e.add("The account number must be 4 to 34 letters, digits or hyphens.");
            e.addAll(FiA1Validators.pattern(config, FiA1.CFG_IFSC_PATTERN, Data.str(d, "ifsc"), "IFSC"));
            boolean controlled = config.bool(CFG_BANK, "*") && config.bool(CFG_BANK_FOUR_EYES, "*");
            String s = cx.source();
            boolean viaRequest = s != null && s.startsWith("BANK_CHANGE:");
            if (controlled && !viaRequest) {
                boolean imp = s != null && (s.startsWith("IMPORT_ROLLBACK:") || (cx.creating() && s.startsWith("IMPORT:")));
                if (!imp) e.add("Vendor bank details are under four-eyes control (" + CFG_BANK_FOUR_EYES + "): raise a vendor bank change request; a second person applies it.");
                for (String f : SYSTEM_FIELDS) {
                    Object prev = cx.previous() == null ? null : cx.previous().get(f);
                    if (d.get(f) != null && !String.valueOf(d.get(f)).equals(String.valueOf(prev))) e.add(f + " is set by the system when a change request is applied.");
                }
            }
            return e;
        }
    }

    /** The change request document: raised by one person, applied by another. */
    @Component
    public static class ChangeHook implements DocHook {
        private final ReferenceApi refs; private final ConfigApi config; private final Clock clock;
        public ChangeHook(@Lazy ReferenceApi refs, ConfigApi config, Clock clock) { this.refs = refs; this.config = config; this.clock = clock; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return VENDOR_BANK_CHANGE; }

        private Map<String, Object> fields(Doc d, Doc current) {
            Map<String, Object> f = new LinkedHashMap<>(current == null ? Map.of() : current.data());
            f.put("vendor", Data.str(d.data(), "vendor"));
            for (String k : DETAIL_FIELDS) { String v = Data.str(d.data(), k); if (v != null) f.put(k, v.trim()); else if (!"accountName".equals(k) && !"accountNumber".equals(k)) f.remove(k); }
            f.put("accountName", Data.str(d.data(), "accountName").trim()); f.put("accountNumber", Data.str(d.data(), "accountNumber").trim());
            if (d.data().get("isDefault") != null) f.put("isDefault", Data.bool(d.data(), "isDefault"));
            return f;
        }

        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (!config.bool(CFG_BANK, "*")) throw new PlatformException.Invalid("The vendor bank master is switched off (configuration " + CFG_BANK + ").");
            String code = Data.str(d.data(), "bankCode").trim().toUpperCase(java.util.Locale.ROOT);
            if (!CODE.matcher(code).matches()) throw new PlatformException.Invalid("The bank record code must be 1-20 characters: A-Z, 0-9, _ and -.");
            Doc cur = refs.find("fi", VENDOR_BANK, code).orElse(null);
            if (cur != null && !Data.str(cur.data(), "vendor").equals(Data.str(d.data(), "vendor"))) throw new PlatformException.Invalid("Bank record " + code + " belongs to another vendor.");
            List<String> errors = refs.check("fi", VENDOR_BANK, code, fields(d, cur), cur == null, by, "BANK_CHANGE:" + (d.number() == null ? "DRAFT" : d.number()));
            if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
            return d.put("bankCode", code);
        }

        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
            if (!"apply".equals(action)) return d;
            if (by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The person who raised a vendor bank change request cannot apply it: a second person must (four eyes).");
            if (!config.bool(CFG_BANK, "*")) throw new PlatformException.Invalid("The vendor bank master is switched off (configuration " + CFG_BANK + ").");
            String code = Data.str(d.data(), "bankCode"), source = "BANK_CHANGE:" + d.number();
            Doc cur = refs.find("fi", VENDOR_BANK, code).orElse(null);
            Map<String, Object> f = fields(d, cur);
            boolean material = cur == null;
            if (cur != null) for (String k : List.of("accountName", "accountNumber", "ifsc", "swift")) if (!String.valueOf(Data.str(cur.data(), k)).equals(String.valueOf(f.get(k)))) material = true;
            LocalDate today = LocalDate.now(clock);
            f.put("verifiedBy", by.username()); f.put("verifiedAt", today.toString()); f.put("changedBy", d.createdBy()); f.put("changedAt", today.toString()); f.put("changeRequest", d.number());
            long hold = config.number(CFG_BANK_HOLD_DAYS, "*");
            if (material && hold > 0) f.put("heldUntil", today.plusDays(hold).toString()); else if (material) f.remove("heldUntil");
            boolean off = Data.bool(d.data(), "deactivate");
            Doc r = cur == null ? refs.create("fi", VENDOR_BANK, code, f, !off, by, source) : refs.update("fi", VENDOR_BANK, code, f, off ? Boolean.FALSE : (cur.status().equals("ACTIVE") ? null : Boolean.TRUE), by, source);
            return d.put("appliedBy", by.username()).put("appliedTo", r.number()).put("heldUntil", f.get("heldUntil"));
        }
    }
}
