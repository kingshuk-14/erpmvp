package com.alphaxine.alphavyne.platform.iam.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 2: service accounts (PLATFORM-014) and emergency access (PLATFORM-010). */
@Component
public class IamW2Permissions implements PermissionProvider {
    public static final String SVC_READ = "iam.svcaccount.read", SVC_MANAGE = "iam.svcaccount.manage", FF_REQUEST = "iam.firefighter.request", FF_APPROVE = "iam.firefighter.approve",
            FF_REVIEW = "iam.firefighter.review", FF_READ = "iam.firefighter.read", SCIM = "iam.scim.provision";

    @Override public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(SVC_READ, "List service accounts (technical users for integrations): roles, expiry, last use"),
                new PermissionDef(SVC_MANAGE, "Create, rotate the secret of, and switch off service accounts (never with the ADMIN role)"),
                new PermissionDef(FF_REQUEST, "Ask for time-boxed emergency (firefighter) access with a reason, see your own requests and end your own access"),
                new PermissionDef(FF_APPROVE, "Approve or reject another person's emergency access request, or end an active one"),
                new PermissionDef(FF_REVIEW, "Review a finished emergency access (not your own, not one you approved) and see what was done during it"),
                new PermissionDef(SCIM, "Provision users through the SCIM endpoint (create, find, switch off; roles only through the configured group mapping, never ADMIN). Give it to a service account role only"),
                new PermissionDef(FF_READ, "See every emergency access request and grant"));
    }
}
