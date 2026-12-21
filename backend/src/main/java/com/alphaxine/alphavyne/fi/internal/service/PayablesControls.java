package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * The switches and controls of the wave A2 payables (A-1302) that more than one feature needs: feature flags, the foreign-currency gate, the MSME due-date cap, and the vendor bank gate
 * (verified, not on hold). With every flag off each method answers "no restriction", so callers behave exactly as before.
 */
@Service
public class PayablesControls {
    private final ConfigApi config;
    private final RecordStores stores;
    private final OrgDirectory org;

    public PayablesControls(ConfigApi config, RecordStores stores, OrgDirectory org) { this.config = config; this.stores = stores; this.org = org; }

    public boolean on(String key, String company) { return config.bool(key, company); }

    /** Refuses (422) when a feature switch is off: a document of a switched-off feature cannot be saved or posted (fail closed). */
    public void require(String key, String company, String what) {
        if (!on(key, company)) throw new PlatformException.Invalid(what + " is switched off for company code " + company + " (configuration " + key + ").");
    }

    // ---- foreign currency -------------------------------------------------------------------------------------------------------------

    /** Foreign-currency payables need both the switch and the chartered accountant's sign-off (A-02, A-782, A-1358). */
    public boolean fxAllowed(String company) { return on(CFG_FX, company) && on(CFG_FX_CA_SIGNED, company); }

    public boolean isForeign(String company, String currency) { return !org.companyCurrency(company).map(c -> c.equals(currency)).orElse(true); }

    /** Throws unless the currency is the company currency or foreign-currency payables are switched on and signed. */
    public void checkCurrency(String company, String currency) {
        if (!isForeign(company, currency) || fxAllowed(company)) return;
        throw new PlatformException.Invalid("Foreign-currency payables ( " + currency + ") are refused: switch on " + CFG_FX + " and record the chartered accountant's sign-off in " + CFG_FX_CA_SIGNED + " (approvals A-02, A-782).");
    }

    public static BigDecimal rate(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            BigDecimal r = new BigDecimal(text.trim());
            if (r.signum() <= 0) throw new PlatformException.Invalid("The exchange rate must be positive.");
            return r;
        } catch (NumberFormatException e) { throw new PlatformException.Invalid("The exchange rate must be a number."); }
    }

    // ---- MSME --------------------------------------------------------------------------------------------------------------------------

    /** The configured cap in days, or 0 when the control is off or unset. */
    public long msmeDays(String company) { return on(CFG_MSME, company) ? Math.max(0, config.number(CFG_MSME_DAYS, company)) : 0; }

    public String msmeClass(String vendor) {
        if (vendor == null) return null;
        return stores.of("fi").find("ref." + FiA1.VENDOR_FI, vendor.toUpperCase(java.util.Locale.ROOT)).filter(d -> "ACTIVE".equals(d.status())).map(d -> Data.str(d.data(), "msmeClass")).orElse(null);
    }

    /** The latest date an MSME vendor's item may stay unpaid (item date plus the configured days), or empty when the control is off, unset, or the vendor is not an MSME. */
    public Optional<LocalDate> msmeDue(String company, String vendor, LocalDate itemDate) {
        long days = msmeDays(company);
        if (days <= 0 || msmeClass(vendor) == null) return Optional.empty();
        return Optional.of(itemDate.plusDays(days));
    }

    /** The due date the payment run and the ageing use: the payment-term date, capped by the MSME date when the control applies. */
    public LocalDate effectiveDue(String company, String vendor, LocalDate itemDate, LocalDate termDue) {
        return msmeDue(company, vendor, itemDate).filter(d -> d.isBefore(termDue)).orElse(termDue);
    }

    // ---- vendor bank --------------------------------------------------------------------------------------------------------------------

    public List<Doc> bankRecords(String vendor) {
        return stores.of("fi").list(RecordStore.Query.of("ref." + VENDOR_BANK).status("ACTIVE").data("vendor", vendor).limit(200));
    }

    /** The vendor's payment account: the record flagged default, else the only active one. */
    public Optional<Doc> paymentAccount(String vendor) {
        List<Doc> all = bankRecords(vendor);
        return all.stream().filter(d -> Data.bool(d.data(), "isDefault")).findFirst().or(() -> all.size() == 1 ? Optional.of(all.get(0)) : Optional.empty());
    }

    /** Why the vendor cannot be paid on the date because of the bank master, or null (also null while the bank master is off). */
    public String bankBlock(String company, String vendor, LocalDate date) {
        if (!on(CFG_BANK, company)) return null;
        Optional<Doc> acc = paymentAccount(vendor);
        if (acc.isEmpty()) return "vendor " + vendor + " has no single active or default bank record (fi.ap.vendorbank.enabled)";
        Doc b = acc.get();
        if (on(CFG_BANK_FOUR_EYES, company) && (Data.str(b.data(), "verifiedBy") == null)) return "bank record " + b.number() + " of vendor " + vendor + " is not verified by a second person";
        String held = Data.str(b.data(), "heldUntil");
        if (held != null && LocalDate.parse(held).isAfter(date)) return "bank details of vendor " + vendor + " changed; payment is on hold until " + held + " (fi.ap.vendorbank.hold_days)";
        return null;
    }

    public List<String> msmeNotes(String company, String vendor, long termDays) {
        List<String> out = new ArrayList<>();
        long cap = msmeDays(company);
        if (cap > 0 && msmeClass(vendor) != null && termDays > cap) out.add("payment term of " + termDays + " days exceeds the MSME limit of " + cap + " days");
        return out;
    }
}
