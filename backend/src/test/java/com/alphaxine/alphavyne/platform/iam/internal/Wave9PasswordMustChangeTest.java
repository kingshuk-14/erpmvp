package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A-820 (forced change) and A-09/A-740 (password policy values): the flag is set by an admin reset and by a handed-over portal login, restricts the session to no permission, clears only on a self-service change. */
class Wave9PasswordMustChangeTest {
    private final TestEnv env = new TestEnv();

    private String portalUser(String name) {
        env.iamStore.insertRole(new IamStore.Role("PORTAL_T", "Portal test", "t", false));
        env.iamStore.setRolePermissions("PORTAL_T", Set.of("audit.event.read"));
        env.iam.create(name, "Customer", null, "one-time-phrase-123", "PORTAL_T", "sales");
        return env.iam.users().stream().filter(u -> u.username().equals(name)).findFirst().orElseThrow().id();
    }

    private Principal session(String id) { return env.iam.authenticate(Map.of("sub", id)); }

    @Test void aHandedOverPortalLoginMustChangeItsPasswordAndHoldsNoPermissionUntilItDoes() {
        String id = portalUser("cust.a");
        assertTrue(env.iam.passwordChangeRequired(id));
        assertTrue(session(id).permissions().isEmpty(), "the session holds nothing: every permission-guarded endpoint refuses");
        assertFalse(env.iam.initialPasswordReplaced("cust.a"));
        env.iam.changePassword(id, "one-time-phrase-123", "customer-own-phrase-456");
        assertFalse(env.iam.passwordChangeRequired(id), "cleared by the successful self-service change");
        assertTrue(session(id).has("audit.event.read"));
        assertTrue(env.iam.initialPasswordReplaced("cust.a"));
    }

    @Test void aFailedChangeDoesNotClearTheFlag() {
        String id = portalUser("cust.b");
        assertThrows(PlatformException.Invalid.class, () -> env.iam.changePassword(id, "wrong-current-pw-1", "customer-own-phrase-456"));
        assertThrows(PlatformException.Invalid.class, () -> env.iam.changePassword(id, "one-time-phrase-123", "short"));
        assertThrows(PlatformException.Invalid.class, () -> env.iam.changePassword(id, "one-time-phrase-123", "one-time-phrase-123"), "the same password again is a reuse");
        assertTrue(env.iam.passwordChangeRequired(id));
        assertTrue(session(id).permissions().isEmpty());
    }

    @Test void anAdministratorResetSetsTheFlagAndItClearsOnlyWhenTheUserChoosesOwn() {
        env.iamStore.insertRole(new IamStore.Role("R_T", "R", "t", false));
        env.iamStore.setRolePermissions("R_T", Set.of("fi.report.read"));
        env.iam.createUser(new IamService.NewUser("emp.c", "Emp", null, "first-pass-phrase-12", List.of("R_T"), Map.of()), "admin");
        String id = env.iam.users().stream().filter(u -> u.username().equals("emp.c")).findFirst().orElseThrow().id();
        assertFalse(env.iam.passwordChangeRequired(id), "an ordinary admin-created user is not forced");
        assertTrue(session(id).has("fi.report.read"));
        env.iam.resetPassword(id, "reset-by-admin-phrase-9", "admin");
        assertTrue(env.iam.passwordChangeRequired(id));
        assertTrue(session(id).permissions().isEmpty());
        assertTrue(env.audit.events.stream().anyMatch(e -> e.action().equals("PASSWORD_RESET") && e.detail() != null && e.detail().contains("must_change")));
        env.iam.changePassword(id, "reset-by-admin-phrase-9", "users-own-phrase-77");
        assertFalse(env.iam.passwordChangeRequired(id));
        assertTrue(session(id).has("fi.report.read"));
    }

    @Test void passwordPolicyDefaultsAre12CharactersHistory5AgeLimitForAdminConsoleUsersOnlyAndNoCompositionRules() {
        assertEquals(12, env.policy.passwordMinLength());
        assertEquals(5, env.policy.passwordHistory());
        assertEquals(180, env.policy.adminMaxAgeDays());
        env.iamStore.insertRole(new IamStore.Role("R_U", "R", "t", false));
        env.iamStore.setRolePermissions("R_U", Set.of("fi.report.read"));
        env.iam.createUser(new IamService.NewUser("plain.user", "Plain", null, "alllowercaseletters", List.of("R_U"), Map.of()), "admin");   // 19 lower-case letters: no composition rule
        var u = env.iamStore.userByUsername("plain.user").orElseThrow();
        env.clock.advance(java.time.Duration.ofDays(400));
        assertTrue(session(u.id()).has("fi.report.read"), "a non-admin user's password is never aged out");
        assertThrows(PlatformException.Invalid.class, () -> env.iam.createUser(new IamService.NewUser("short.one", "S", null, "elevenchars", List.of("R_U"), Map.of()), "admin"));
    }
}
