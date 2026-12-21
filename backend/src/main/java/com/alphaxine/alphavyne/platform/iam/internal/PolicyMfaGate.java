package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * MFA is mandatory (A-09): required for everyone while the policy says so (default), and ALWAYS for anyone who can open the admin
 * console, regardless of the policy. External customer-portal logins (WP-13) always need it too.
 */
@Component
public class PolicyMfaGate implements MfaGate {
    private final SecurityPolicyService policy;

    public PolicyMfaGate(SecurityPolicyService policy) { this.policy = policy; }

    @Override
    public boolean required(IamStore.User user, Set<String> permissions) {
        return permissions.contains(IamPermissions.ADMIN_CONSOLE) || IamPermissions.isExternal(permissions) || policy.mfaRequiredForAll();
    }
}
