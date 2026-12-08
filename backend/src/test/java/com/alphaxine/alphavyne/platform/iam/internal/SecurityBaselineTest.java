package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-12 item 3: the approved baseline (MFA for everyone incl. admins, 12 characters, history 5, lockout 5/15, 10 recovery codes, 180-day admin password age). */
class SecurityBaselineTest {
    private final TestEnv env = new TestEnv();

    private String value(String key) { return env.policy.view().items().stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow().value(); }

    @Test void theProductDefaultsAreTheApprovedBaseline() {
        assertEquals("true", value(SecurityPolicyService.MFA_REQUIRED_ALL));
        assertEquals("12", value(SecurityPolicyService.PW_MIN_LENGTH));
        assertEquals("5", value(SecurityPolicyService.PW_HISTORY));
        assertEquals("5", value(SecurityPolicyService.LOCK_MAX_FAILED));
        assertEquals("15", value(SecurityPolicyService.LOCK_MINUTES));
        assertEquals("180", value(SecurityPolicyService.ADMIN_MAX_AGE_DAYS));
        assertEquals(10, MfaService.RECOVERY_CODES);
    }

    @Test void thePolicyCanBeTightenedButNeverWeakenedBelowTheBaseline() {
        for (Map<String, String> weaker : List.of(Map.of(SecurityPolicyService.PW_MIN_LENGTH, "11"), Map.of(SecurityPolicyService.PW_MIN_LENGTH, "8"),
                Map.of(SecurityPolicyService.PW_HISTORY, "4"), Map.of(SecurityPolicyService.PW_HISTORY, "0"),
                Map.of(SecurityPolicyService.LOCK_MAX_FAILED, "6"), Map.of(SecurityPolicyService.LOCK_MAX_FAILED, "20"),
                Map.of(SecurityPolicyService.LOCK_MINUTES, "14"), Map.of(SecurityPolicyService.LOCK_MINUTES, "1"),
                Map.of(SecurityPolicyService.ADMIN_MAX_AGE_DAYS, "181"), Map.of(SecurityPolicyService.ADMIN_MAX_AGE_DAYS, "0"),
                Map.of(SecurityPolicyService.ADMIN_MAX_AGE_DAYS, "never"), Map.of(SecurityPolicyService.ADMIN_MAX_AGE_DAYS, "-1"), Map.of(SecurityPolicyService.ADMIN_MAX_AGE_DAYS, ""))) {
            assertThrows(PlatformException.Invalid.class, () -> env.policy.update(weaker, "a"), weaker.toString());
        }
        env.policy.update(Map.of(SecurityPolicyService.PW_MIN_LENGTH, "14", SecurityPolicyService.PW_HISTORY, "8", SecurityPolicyService.LOCK_MAX_FAILED, "3",
                SecurityPolicyService.LOCK_MINUTES, "30", SecurityPolicyService.ADMIN_MAX_AGE_DAYS, "90"), "a");
        assertEquals(90, env.policy.adminMaxAgeDays());
    }

    @Test void aWeakerValueStoredBeforeTheFloorsExistedIsRaisedWhenRead() {
        env.secStore.setPolicy(SecurityPolicyService.PW_MIN_LENGTH, "8", "legacy", env.clock.instant());
        env.secStore.setPolicy(SecurityPolicyService.PW_HISTORY, "0", "legacy", env.clock.instant());
        env.secStore.setPolicy(SecurityPolicyService.LOCK_MAX_FAILED, "20", "legacy", env.clock.instant());
        env.secStore.setPolicy(SecurityPolicyService.LOCK_MINUTES, "1", "legacy", env.clock.instant());
        env.secStore.setPolicy(SecurityPolicyService.ADMIN_MAX_AGE_DAYS, "9999", "legacy", env.clock.instant());
        assertEquals(12, env.policy.passwordMinLength());
        assertEquals(5, env.policy.passwordHistory());
        assertEquals(5, env.policy.maxFailedAttempts());
        assertEquals(Duration.ofMinutes(15), env.policy.lockDuration());
        assertEquals(180, env.policy.adminMaxAgeDays());
    }

    @Test void mfaIsAlwaysRequiredForAdministratorsEvenWhenSwitchedOffForEveryoneElse() {
        env.policy.update(Map.of(SecurityPolicyService.MFA_REQUIRED_ALL, "false"), "a");
        PolicyMfaGate gate = new PolicyMfaGate(env.policy);
        assertTrue(gate.required(null, Set.of(IamPermissions.ADMIN_CONSOLE)), "no admin exemption");
        assertFalse(gate.required(null, Set.of("fi.journal.read")));
        env.policy.update(Map.of(SecurityPolicyService.MFA_REQUIRED_ALL, "true"), "a");
        assertTrue(gate.required(null, Set.of("fi.journal.read")));
    }

    @Test void anAdministratorPasswordOlderThanTheMaximumAgeRefusesSignIn() {
        env.admin();                                                                  // admin user, password set "now"
        env.iam.login("admin", TestEnv.PW);                                          // fresh: reaches the MFA challenge
        env.clock.advance(Duration.ofDays(179));
        env.iam.login("admin", TestEnv.PW);                                          // day 179: still fine
        env.clock.advance(Duration.ofDays(2));                                       // day 181
        PlatformException e = assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login("admin", TestEnv.PW));
        assertTrue(e.getMessage().contains("expired"), e.getMessage());
        assertEquals(1, env.audit.count("LOGIN_REFUSED_PASSWORD_EXPIRED"));
        assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login("admin", "wrong-password-xx"));   // a wrong password still looks like any other failure
        String id = env.iam.users().get(0).id();
        env.iam.resetPassword(id, "brand-new-long-phrase-1", "someone-else");     // another administrator resets it: the clock starts again
        env.iam.login("admin", "brand-new-long-phrase-1");
    }

    @Test void theAgeRuleAppliesToAdministratorsOnly() {
        env.admin();
        env.iam.createUser(new IamService.NewUser("clerk", "Clerk", null, "long-secret-phrase-123", List.of(), Map.of()), "admin");
        env.clock.advance(Duration.ofDays(400));
        env.iam.login("clerk", "long-secret-phrase-123");                                // not an administrator: not subject to the maximum age
        assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login("admin", TestEnv.PW));
    }
}
