package com.alphaxine.alphavyne.hcm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 3 HCM permissions that are not document or reference permissions. New: none is seeded into a role here (listed in the wave notes). */
@Component
public class HcmW3Permissions implements PermissionProvider {
    public static final String COMPOFF_EXPIRE = "hcm.compoff.expire", PREBOARD_LINK = "hcm.preboardlink.manage", CAMPAIGN_REPORT = "hcm.nurturecampreport.read", COUNTRY_REPORT = "hcm.countrydata.report", LETTER_GENERATE = "hcm.letter.generate",
            RETENTION_REPORT = "hcm.retentionreport.read", JOB_RUN = "hcm.w3jobs.run", MASTER_GAPS = "hcm.employeemaster.gaps", CANDIDATE_IMPORT = "hcm.candidate.import", EMPSKILL_IMPORT = "hcm.empskill.import";

    @Override public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(COMPOFF_EXPIRE, "Take expired, unused compensatory time off the leave balance (dry run or apply; HCM-040)"),
                new PermissionDef(PREBOARD_LINK, "Create or revoke the one-time link with which a new hire does the pre-boarding tasks without a login (HCM-063)"),
                new PermissionDef(CAMPAIGN_REPORT, "Candidate nurturing campaign report: messages handed over per step, reachable candidates (HCM-062)"),
                new PermissionDef(COUNTRY_REPORT, "Report of employees whose country-specific data breaks the rules of the country, without the values (HCM-011)"),
                new PermissionDef(LETTER_GENERATE, "Generate an HR letter (appointment, increment, experience, relieving) from a template for an employee (HCM-017, HCM-071)"),
                new PermissionDef(RETENTION_REPORT, "Report of HR records past their retention period (HCM-114)"),
                new PermissionDef(CANDIDATE_IMPORT, "Import candidates from a previous system (data migration; consent is never imported)"),
                new PermissionDef(EMPSKILL_IMPORT, "Import employee skills (data migration)"),
                new PermissionDef(MASTER_GAPS, "Report of active people missing a required employee field, field names only (HCM-001)"),
                new PermissionDef(JOB_RUN, "Run the wave 3 HCM jobs on demand (comp-off expiry, nurturing campaigns)"));
    }
}
