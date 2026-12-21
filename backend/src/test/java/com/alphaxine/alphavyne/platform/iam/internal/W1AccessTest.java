package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryAccessStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave-1 account tools (PLATFORM-002, 011, 013, 019, 022, 023). */
class W1AccessTest {
    private final TestEnv env = new TestEnv();
    private final InMemoryAccessStore store = new InMemoryAccessStore();
    private final AccessService access = new AccessService(env.iamStore, store, env.config, env.audit, env.clock, env.iam);

    private void on(String key, Object v) { env.config.activate(key, "*", env.config.saveDraft(key, "*", v, "t", "admin").version(), "admin"); }

    private void role(String code, String... perms) {
        env.iam.createRole(code, code, "", "admin");
        env.iam.setRolePermissions(code, List.of(perms), "admin");
    }

    @Test void activityShowsLastSignInFailuresAndInactiveUsers() {
        env.admin();
        env.user("ann", List.of(), Map.of());
        env.iam.createUser(new IamService.NewUser("never", "Never", null, TestEnv.PW, List.of(), Map.of()), "admin");
        assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login("ann", "wrong-password-xx"));
        env.clock.advance(Duration.ofDays(100));
        Map<String, Object> r = access.activityReport();
        @SuppressWarnings("unchecked") List<AccessService.ActivityRow> rows = (List<AccessService.ActivityRow>) r.get("users");
        AccessService.ActivityRow ann = rows.stream().filter(x -> x.username().equals("ann")).findFirst().orElseThrow();
        assertTrue(ann.lastLoginAt() != null && ann.lastFailedAt() != null && ann.loginCount() == 1 && ann.inactive());
        assertTrue(rows.stream().filter(x -> x.username().equals("never")).findFirst().orElseThrow().lastLoginAt() == null);
        assertEquals(3L, r.get("inactive"));
    }

    @Test void explainNamesTheRolesThatGrantOrWouldGrant() {
        env.admin();
        role("POSTER", "fi.journal.post");
        env.user("bob", List.of(), Map.of());
        AccessService.Explanation e = access.explain("bob", "fi.journal.post");
        assertFalse(e.granted());
        assertTrue(e.rolesThatWouldGrant().contains("POSTER"));
        env.iam.updateUser(env.iamStore.userByUsername("bob").orElseThrow().id(), new IamService.UserUpdate(null, null, null, List.of("POSTER"), null), "admin");
        assertTrue(access.explain("bob", "fi.journal.post").granted());
        assertFalse(access.explain("bob", "no.such.perm").permissionExists());
    }

    @Test void compositeRolesAreTransitiveAcyclicAndNeverIncludeAdmin() {
        env.admin();
        role("RA", "fi.journal.post");
        role("RB", "fi.report.read");
        role("RC", "audit.event.read");
        Principal u = env.user("carl", List.of("RC"), Map.of());
        assertFalse(u.has("fi.journal.post"));
        access.setIncludes("RC", List.of("RB"), "admin");
        access.setIncludes("RB", List.of("RA"), "admin");
        Principal u2 = env.authenticate(env.iam.login("carl", TestEnv.PW).token());
        assertTrue(u2.has("fi.journal.post") && u2.has("fi.report.read") && u2.has("audit.event.read"));
        assertThrows(PlatformException.Invalid.class, () -> access.setIncludes("RA", List.of("RC"), "admin"));   // A -> C -> B -> A
        assertThrows(PlatformException.Invalid.class, () -> access.setIncludes("RA", List.of("RA"), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> access.setIncludes("RA", List.of("ADMIN"), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> access.setIncludes("ADMIN", List.of("RA"), "admin"));
        assertTrue(access.explain("carl", "fi.journal.post").grantedByRoles().contains("RA"));
        assertTrue(env.audit.count("ROLE_INCLUDES_CHANGED") >= 2);
    }

    @Test void sessionsAreOffByDefaultThenTrackedIdleAndRevocable() {
        env.admin();
        assertTrue(((List<?>) access.sessions(true).get("sessions")).isEmpty());
        on(IamConfigKeys.SESSION_TRACKING, true);
        on(IamConfigKeys.SESSION_IDLE, 30L);
        String token = env.iam.login("admin", TestEnv.PW).token();
        assertEquals("admin", env.authenticate(token).username());
        assertEquals(1, ((List<?>) access.sessions(true).get("sessions")).size());
        env.clock.advance(Duration.ofMinutes(20));
        env.authenticate(token);                                  // still within the idle window, last-seen moves
        env.clock.advance(Duration.ofMinutes(20));
        env.authenticate(token);                                  // 20 minutes since the last use
        env.clock.advance(Duration.ofMinutes(31));
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(token));   // idle
        String t2 = env.iam.login("admin", TestEnv.PW).token();
        env.authenticate(t2);
        assertEquals(1, access.revoke(null, "admin", "root"));
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(t2));
        assertEquals("REVOKED", ((List<AccessService.SessionRow>) access.sessions(false).get("sessions")).get(0).state());
    }

    @Test void aLimitOnConcurrentSessionsEndsTheOldest() {
        env.admin();
        on(IamConfigKeys.SESSION_TRACKING, true);
        String t1 = env.iam.login("admin", TestEnv.PW).token();
        env.clock.advance(Duration.ofSeconds(5));
        String t2 = env.iam.login("admin", TestEnv.PW).token();
        env.authenticate(t1);
        env.authenticate(t2);                                      // no limit by default
        on(IamConfigKeys.SESSION_MAX, 2L);
        env.clock.advance(Duration.ofSeconds(5));
        String t3 = env.iam.login("admin", TestEnv.PW).token();
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(t1), "the oldest was ended");
        env.authenticate(t2);
        env.authenticate(t3);
    }

    @Test void signOutEndsTheServerSideSession() {
        env.admin();
        on(IamConfigKeys.SESSION_TRACKING, true);
        String t = env.iam.login("admin", TestEnv.PW).token();
        env.authenticate(t);
        assertTrue(env.iam.logout("admin"));
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(t));
        assertFalse(env.iam.logout("admin"), "nothing left to end");
    }

    @Test void aTokenIssuedBeforeTrackingWasSwitchedOnIsRefused() {
        env.admin();
        String old = env.iam.login("admin", TestEnv.PW).token();
        on(IamConfigKeys.SESSION_TRACKING, true);
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(old));   // fail closed
    }

    @Test void resetPasswordEndsTheSessions() {
        env.admin();
        on(IamConfigKeys.SESSION_TRACKING, true);
        env.user("dan", List.of(), Map.of());
        String t = env.iam.login("dan", TestEnv.PW).token();
        env.authenticate(t);
        env.iam.resetPassword(env.iamStore.userByUsername("dan").orElseThrow().id(), "another-long-password-9", "admin");
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(t));
    }

    @Test void groupMappingFollowsTheIdpGroupsButNeverAdminOrUnmappedRoles() {
        TestEnv oidc = new TestEnv(true, false);
        InMemoryAccessStore st = new InMemoryAccessStore();
        AccessService a = new AccessService(oidc.iamStore, st, oidc.config, oidc.audit, oidc.clock, oidc.iam);
        oidc.iam.createRole("SALES", "Sales", "", "x");
        oidc.iam.createRole("BUYER", "Buyer", "", "x");
        oidc.iam.createRole("MANUAL", "Manual", "", "x");
        a.setGroup("g-sales", List.of("SALES"), "x");
        a.setGroup("g-buy", List.of("BUYER"), "x");
        assertThrows(PlatformException.Invalid.class, () -> a.setGroup("g-admin", List.of("ADMIN"), "x"));
        Map<String, Object> claims = Map.of("preferred_username", "olga", "groups", List.of("g-sales"));
        oidc.iam.authenticate(claims);                                                    // flag off: provisioned without roles
        String id = oidc.iamStore.userByUsername("olga").orElseThrow().id();
        assertEquals(Set.of(), oidc.iamStore.userRoles(id));
        oidc.config.saveDraft(IamConfigKeys.GROUP_MAPPING, "*", true, "t", "x");
        oidc.config.activate(IamConfigKeys.GROUP_MAPPING, "*", 1, "x");
        oidc.iamStore.setUserRoles(id, Set.of("MANUAL", "BUYER"));
        oidc.iam.authenticate(claims);
        assertEquals(Set.of("MANUAL", "SALES"), oidc.iamStore.userRoles(id));              // BUYER followed the missing group, MANUAL untouched
    }

    @Test void accessReviewConfirmRevokeAndApply() {
        Principal admin = env.admin();
        role("POSTER", "fi.journal.post");
        env.user("eve", List.of("POSTER"), Map.of());
        env.user("fay", List.of("POSTER"), Map.of());
        Principal root = env.authenticate(env.iam.login("admin", TestEnv.PW).token());
        Map<String, Object> started = access.start(new AccessService.StartRequest("Q4 review", "2026-12-31", "admin", null, null), root);
        AccessService.CampaignView c = (AccessService.CampaignView) started.get("campaign");
        assertEquals(2, c.total());                                                        // admin does not review themselves
        assertEquals(List.of("admin"), started.get("skippedSelfReview"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> mine = access.myReviews(root);
        long eve = (Long) mine.stream().filter(m -> m.get("username").equals("eve")).findFirst().orElseThrow().get("id");
        long fay = (Long) mine.stream().filter(m -> m.get("username").equals("fay")).findFirst().orElseThrow().get("id");
        assertThrows(PlatformException.Invalid.class, () -> access.decide(eve, "REVOKED", " ", root));   // a reason is required
        access.decide(fay, "CONFIRMED", null, root);
        access.decide(eve, "REVOKED", "left the team", root);
        Principal other = env.user("gus", List.of(), Map.of());
        assertThrows(PlatformException.Forbidden.class, () -> access.decide(eve, "CONFIRMED", null, other));
        Map<String, Object> closed = access.close(c.id(), true, root);
        assertEquals(List.of("eve"), closed.get("accessRemoved"));
        assertEquals(Set.of(), env.iamStore.userRoles(env.iamStore.userByUsername("eve").orElseThrow().id()));
        assertEquals(Set.of("POSTER"), env.iamStore.userRoles(env.iamStore.userByUsername("fay").orElseThrow().id()));
        assertThrows(PlatformException.Conflict.class, () -> access.close(c.id(), true, root));
    }

    @Test void extraScopeTypesMustBeDeclared() {
        env.admin();
        assertThrows(PlatformException.Invalid.class, () -> env.user("hal", List.of(), Map.of("COST_CENTRE", List.of("1000"))));
        on(IamConfigKeys.SCOPE_TYPES, List.of("COST_CENTRE"));
        Principal p = env.user("ivy", List.of(), Map.of("COST_CENTRE", List.of("1000")));
        assertTrue(p.canAccess("COST_CENTRE", "1000"));
    }
}
