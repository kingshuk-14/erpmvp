package com.alphaxine.alphavyne.platform.iam.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave-1 account tools: activity report, access explanation, composite roles, group mapping, access reviews and sessions. */
@Component
public class IamAccessPermissions implements PermissionProvider {
    public static final String ACTIVITY_READ = "iam.useractivity.read", EXPLAIN_READ = "iam.explain.read", COMPOSITE_READ = "iam.composite.read", COMPOSITE_UPDATE = "iam.composite.update",
            GROUPMAP_READ = "iam.groupmap.read", GROUPMAP_UPDATE = "iam.groupmap.update", RECERT_READ = "iam.recert.read", RECERT_MANAGE = "iam.recert.manage", RECERT_REVIEW = "iam.recert.review",
            SESSION_READ = "iam.session.read", SESSION_REVOKE = "iam.session.revoke", SETTING_PUBLISH = "iam.setting.publish";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(ACTIVITY_READ, "See last sign-in, failed sign-ins, locked and inactive users"),
                new PermissionDef(EXPLAIN_READ, "Explain why a user does or does not hold a permission (the roles that grant it)"),
                new PermissionDef(COMPOSITE_READ, "See which roles include other roles (composite roles)"),
                new PermissionDef(COMPOSITE_UPDATE, "Define which roles a role includes"),
                new PermissionDef(GROUPMAP_READ, "See the identity-provider group to role mapping"),
                new PermissionDef(GROUPMAP_UPDATE, "Change the identity-provider group to role mapping"),
                new PermissionDef(RECERT_READ, "See access-review campaigns and their results"),
                new PermissionDef(RECERT_MANAGE, "Start and close an access-review campaign"),
                new PermissionDef(RECERT_REVIEW, "Confirm or revoke the access of the users assigned to you in an access-review campaign"),
                new PermissionDef(SESSION_READ, "See the signed-in sessions of users"),
                new PermissionDef(SESSION_REVOKE, "End the session of a user"),
                new PermissionDef(SETTING_PUBLISH, "Publish a saved list view or dashboard layout for everybody"));
    }
}
