package com.alphaxine.alphavyne.hcm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 2 HCM: permissions whose codes the B1 provider named but did not catalogue (compa-ratio, access log, rate lookup, DSAR actions, candidate duplicates), and the offer link. */
@Component
public class HcmW2Permissions implements PermissionProvider {
    public static final String OFFER_LINK = "hcm.offerlink.create", BANK_ENCRYPT = "hcm.bankencrypt.run";

    @Override public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(HcmB1Permissions.COMPA_READ, "Compa-ratio report: pay against the pay-grade midpoint, aggregated per grade (individual rows only when hcm.comparatio.individual is on; HR with all-scope only; HCM-085)"),
                new PermissionDef(HcmB1Permissions.ACCESS_LOG_READ, "See who read sensitive HR records (read-access log, HCM-025)"),
                new PermissionDef(HcmB1Permissions.RATE_LOOKUP, "Look up the per-diem and mileage rate valid on a date (HCM-102)"),
                new PermissionDef(HcmB1Permissions.DSAR_EXPORT, "Export everything HR holds about one person for a data subject access request (HCM-115; reads are audited)"),
                new PermissionDef(HcmB1Permissions.DSAR_ERASE, "Anonymise a former employee for an approved erasure request, after the retention period and with no legal hold (HCM-115)"),
                new PermissionDef(HcmB1Permissions.DUPLICATES_READ, "See candidates that look like the same person (same e-mail or phone; HCM-056)"),
                new PermissionDef(BANK_ENCRYPT, "Encrypt the bank account numbers already stored (and move them to a new key) once bank encryption is switched on (PLATFORM-125)"),
                new PermissionDef(OFFER_LINK, "Create the one-time link with which a candidate accepts or declines a sent offer (HCM-059)"));
    }
}
