package com.alphaxine.alphavyne.platform.privacy.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PrivacyPermissions implements PermissionProvider {
    public static final String RETENTION_READ = "privacy.retention.read", RETENTION_RUN = "privacy.retention.run", SUBJECT_READ = "privacy.subject.read", SUBJECT_ERASE = "privacy.subject.erase",
            INVENTORY_READ = "privacy.inventory.read", REQUEST_REPORT = "privacy.request.report", READLOG_READ = "privacy.readlog.read", READLOG_REVIEW = "privacy.readlog.review", HOLD_READ = "privacy.legalhold.read", HOLD_MANAGE = "privacy.legalhold.manage", DOCS_ACCESS = "privacy.docs.access";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new PrivacyTypes(), new PermissionDef(RETENTION_READ, "See what the retention run would delete (counts per data class, retention periods)"),
                new PermissionDef(RETENTION_RUN, "Run the retention purge now (also needs privacy.retention.enabled)"),
                new PermissionDef(SUBJECT_READ, "Look up what the platform holds about one person (data-subject access request) and export it"),
                new PermissionDef(SUBJECT_ERASE, "Erase what the platform logs hold about one person (also needs privacy.subject.erase_enabled)"),
                new PermissionDef(READLOG_READ, "See who viewed sensitive records (read-access log) and the readers with the most reads"),
                new PermissionDef(READLOG_REVIEW, "Confirm or question a logged read (never your own)"),
                new PermissionDef(HOLD_READ, "See the legal holds"),
                new PermissionDef(HOLD_MANAGE, "Place a legal hold on a person (or everyone) and lift one placed by someone else; erasure and the retention run refuse while it is active"),
                new PermissionDef(DOCS_ACCESS, "Open the consent records, data subject requests and recovery drill log screens (each kind still checks its own permission)"),
                new PermissionDef(REQUEST_REPORT, "See open data subject requests that are past their due date, and counts by status (PLATFORM-123)"),
                new PermissionDef(INVENTORY_READ, "See the personal-data inventory: tagged fields per document type, and fields that look personal but are not tagged"));
    }
}
