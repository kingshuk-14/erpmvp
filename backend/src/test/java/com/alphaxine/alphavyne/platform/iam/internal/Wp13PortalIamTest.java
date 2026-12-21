package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-13: MFA is always required for customer-portal logins, their session is short, and the one-time password is detected as replaced. */
class Wp13PortalIamTest {
    private final TestEnv env = new TestEnv();

    @Test void mfaIsRequiredForPortalLoginsEvenWhenThePolicySwitchesItOffForEveryoneElse() {
        env.policy.update(Map.of(SecurityPolicyService.MFA_REQUIRED_ALL, "false"), "a");
        PolicyMfaGate gate = new PolicyMfaGate(env.policy);
        assertTrue(gate.required(null, Set.of("sd.portal.access", "sd.portal.orders")), "no exemption for an external login");
        assertTrue(gate.required(null, Set.of("sd.portal.tickets")));
        assertFalse(gate.required(null, Set.of("sd.order.read")));
        assertTrue(IamPermissions.isExternal(Set.of("x.y", "sd.portal.account")));
        assertFalse(IamPermissions.isExternal(Set.of()));
    }

    @Test void anExternalSessionIsNeverLongerThanThirtyMinutes() {
        Duration normal = env.iam.tokenTtl(Set.of("fi.journal.read"));
        assertEquals(env.tokens.defaultTtl(), normal);
        assertTrue(env.tokens.defaultTtl().compareTo(IamService.EXTERNAL_SESSION_TTL) > 0, "the default session is longer than the external cap, so the cap bites");
        assertEquals(IamService.EXTERNAL_SESSION_TTL, env.iam.tokenTtl(Set.of("sd.portal.access")));
    }

    @Test void theOneTimePasswordCountsAsReplacedOnlyAfterAChange() {
        env.iam.createUser(new IamService.NewUser("cust1", "Cust", null, "one-time-phrase-123", List.of(), Map.of()), "sales");
        assertFalse(env.iam.initialPasswordReplaced("cust1"));
        assertFalse(env.iam.initialPasswordReplaced("nobody"), "unknown login: fail closed");
        String id = env.iam.users().get(0).id();
        env.iam.changePassword(id, "one-time-phrase-123", "customer-own-phrase-456");
        assertTrue(env.iam.initialPasswordReplaced("cust1"));
    }
}
