package com.alphaxine.alphavyne.hcm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Switches and policy values of the HCM gap wave 2. All off by default, fail closed. No statutory value ships. */
@Component
public class HcmW2Config implements ConfigKeyProvider {
    public static final String ATTACHMENTS = "hcm.attachments.enabled", COMPA = "hcm.comparatio.enabled", COMPA_INDIVIDUAL = "hcm.comparatio.individual", RATES = "hcm.rates.enabled",
            OFFER_ACCEPT = "hcm.offer.e_acceptance.enabled", BANK_ENCRYPT = "hcm.bank.encrypt_enabled", CALENDAR = "hcm.calendar.code", OFFER_DAYS = "hcm.offer.e_acceptance.valid_days", DSAR_EXPORT = "hcm.dsar.export_enabled", DSAR_ERASE = "hcm.dsar.erase_enabled",
            ERASE_FIELDS = "hcm.dsar.erase_fields", DUPLICATE_MODE = "hcm.candidate.duplicate_mode";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(ATTACHMENTS, ValueType.BOOLEAN, "Files on an employee document (HCM-016) and CVs on a candidate (HCM-056), kept in the document store (needs documents.dms.enabled). Who may see them follows the document's own visibility (A-1615)", false),
                new ConfigKeySpec(COMPA, ValueType.BOOLEAN, "Compa-ratio report (HCM-085): salary against the midpoint of the pay grade, per grade. Off: refused (A-1623)", false),
                new ConfigKeySpec(COMPA_INDIVIDUAL, ValueType.BOOLEAN, "The compa-ratio report also lists one row per person (HR with all-scope only). Off: aggregates per grade only", false),
                new ConfigKeySpec(RATES, ValueType.BOOLEAN, "Per-diem and mileage rate lookup from the rate tables (HCM-102). Off: refused (A-1613)", false),
                new ConfigKeySpec(CALENDAR, ValueType.STRING, "Code of a shared calendar (calendar module, PLATFORM-033) whose holidays leave and time counting uses instead of HCM's own holiday list. Blank = HCM's own list. If the calendar does not exist, counting is refused rather than guessed", ""),
                new ConfigKeySpec(BANK_ENCRYPT, ValueType.BOOLEAN, "Bank account numbers are stored encrypted (PLATFORM-125 field cipher; needs secrets.field.* configured). Old plain values stay readable until the migration action encrypts them. Off = stored as before", false),
                new ConfigKeySpec(OFFER_ACCEPT, ValueType.BOOLEAN, "Candidates accept or decline a sent offer through a one-time link (HCM-059). Click-to-accept with a typed name, internal evidence only, not a qualified e-signature (A-2009)", false),
                new ConfigKeySpec(OFFER_DAYS, ValueType.NUMBER, "Days an offer link stays valid (never longer than the offer's own valid-until date)", 7L),
                new ConfigKeySpec(DSAR_EXPORT, ValueType.BOOLEAN, "Export of one person's HR data for a data subject access request (HCM-115). Off: refused (A-1605)", false),
                new ConfigKeySpec(DSAR_ERASE, ValueType.BOOLEAN, "Anonymisation of a former employee for an approved erasure request (HCM-115). Off by default; needs the retention period to have passed and no legal hold (A-1605, A-1800)", false),
                new ConfigKeySpec(ERASE_FIELDS, ValueType.STRING_LIST, "Fields of the employee record that anonymisation overwrites (those that exist)", List.of("name", "email", "personalEmail", "phone", "mobile", "dateOfBirth", "gender", "address", "nationality", "emergencyContact")),
                new ConfigKeySpec(DUPLICATE_MODE, ValueType.STRING, "Candidates with the same e-mail address or phone number: off, warn (the new candidate is marked) or block (A-1615)", "off"));
    }
}
