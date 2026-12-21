package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave B2 sourcing reports and flows that are not document actions (those come from the document types). */
@Component
public class SrcB2Permissions implements PermissionProvider {
    public static final String MIGRATE_PROFILE = "src.supprofile.import", MIGRATE_DOC = "src.supdoc.import", MIGRATE_CONTRACT = "src.contract.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(SrcB2.P_DASHBOARD, "View the sourcing operations dashboard (cycle time, participation, savings)"), new PermissionDef(SrcB2.P_COPY, "Copy a sourcing event or start one from a template"),
                new PermissionDef(SrcB2.P_B2SPEND, "View spend including invoices without a purchase order"), new PermissionDef(SrcB2.P_REGREQ, "View the registration requirements of a supplier registration"),
                new PermissionDef(MIGRATE_PROFILE, "Import supplier profiles (data migration)"), new PermissionDef(MIGRATE_DOC, "Import supplier documents (data migration)"), new PermissionDef(MIGRATE_CONTRACT, "Import contracts as drafts (data migration)"));
    }
}
