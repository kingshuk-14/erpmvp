package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.audit.api.AuditReader;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-014 (service accounts) and PLATFORM-010 (emergency access). */
class W2AccessTest {
    private final TestEnv env = new TestEnv();
    private final InMemoryRecordStores records = new InMemoryRecordStores();
    private final com.alphaxine.alphavyne.platform.config.internal.ConfigService cfg = new com.alphaxine.alphavyne.platform.config.internal.ConfigService(env.configStore, env.audit, env.clock,
            List.of(new ServiceAccountService.Keys(), new FirefighterService.Keys(), new ScimService.Keys()), false, "");
    private final List<AuditReader.Entry> audited = new ArrayList<>();
    private final ServiceAccountService svc = new ServiceAccountService(records, env.iamStore, new PasswordHasher(1000), env.tokens, cfg, env.audit, env.clock, env.iam);
    private final FirefighterService ff = new FirefighterService(records, env.iamStore, cfg, env.audit, env.clock, (m, t, o, l) -> audited, env.iam);

    private void on(String key, Object v) { cfg.activate(key, "*", cfg.saveDraft(key, "*", v, "t", "admin").version(), "admin"); }

    private void role(String code, String... perms) {
        env.iam.createRole(code, code, "", "admin");
        env.iam.setRolePermissions(code, List.of(perms), "admin");
    }

    @Test void serviceAccountsAreOffByDefaultAndNeverAdmin() {
        env.admin();
        role("INTEG", "fi.journal.read");
        role("BAD", "fi.journal.read", "iam.user.update");
        Principal admin = env.user("boss", List.of("ADMIN"), Map.of());
        assertThrows(PlatformException.Conflict.class, () -> svc.create("bi-feed", "BI", Set.of("INTEG"), Map.of(), null, admin));
        assertThrows(PlatformException.Unauthorized.class, () -> svc.token("bi-feed", "x"));
        on(ServiceAccountService.ENABLED, true);
        assertThrows(PlatformException.Invalid.class, () -> svc.create("bi-feed", "BI", Set.of("ADMIN"), Map.of(), null, admin));
        assertThrows(PlatformException.Invalid.class, () -> svc.create("bi-feed", "BI", Set.of("BAD"), Map.of(), null, admin));
        assertThrows(PlatformException.Invalid.class, () -> svc.create("X", "BI", Set.of("INTEG"), Map.of(), null, admin));
    }

    @Test void clientCredentialsGiveATokenWithTheAccountsCurrentPermissions() {
        env.admin();
        role("INTEG", "fi.journal.read");
        on(ServiceAccountService.ENABLED, true);
        Principal admin = env.user("boss", List.of("ADMIN"), Map.of("COMPANY_CODE", List.of("*")));
        ServiceAccountService.Created c = svc.create("bi-feed", "BI feed", Set.of("INTEG"), Map.of("COMPANY_CODE", Set.of("1000")), null, admin);
        assertTrue(c.clientSecret().length() >= 40);
        assertFalse(svc.list().toString().contains(c.clientSecret()), "the secret is never listed");
        ServiceAccountService.Token t = svc.token("bi-feed", c.clientSecret());
        Principal p = env.authenticate(t.token());
        assertEquals("svc:bi-feed", p.username());
        assertEquals(Set.of("fi.journal.read"), p.permissions());
        assertTrue(p.canAccess("COMPANY_CODE", "1000") && !p.canAccess("COMPANY_CODE", "2000"));
        assertThrows(PlatformException.Unauthorized.class, () -> svc.token("bi-feed", "wrong"));
        assertThrows(PlatformException.Unauthorized.class, () -> svc.token("nobody", c.clientSecret()));
        assertEquals(1, env.audit.count("SVCACCOUNT_LOGIN"));
        // a role change applies at once; a switch-off ends the token
        env.iam.setRolePermissions("INTEG", List.of("fi.journal.read", "admin.console.access", "iam.user.update"), "admin");
        assertEquals(Set.of("fi.journal.read"), env.authenticate(t.token()).permissions(), "identity administration is stripped even if a role gains it");
        svc.setActive("bi-feed", false, admin);
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(t.token()));
        assertThrows(PlatformException.Unauthorized.class, () -> svc.token("bi-feed", c.clientSecret()));
    }

    @Test void rotationInvalidatesTheOldSecretAndExpiryStopsTheAccount() {
        env.admin();
        role("INTEG", "fi.journal.read");
        on(ServiceAccountService.ENABLED, true);
        Principal admin = env.user("boss", List.of("ADMIN"), Map.of());
        ServiceAccountService.Created c = svc.create("erp-sync", "Sync", Set.of("INTEG"), null, env.clock.instant().plus(Duration.ofDays(10)), admin);
        ServiceAccountService.Created r = svc.rotate("erp-sync", admin);
        assertThrows(PlatformException.Unauthorized.class, () -> svc.token("erp-sync", c.clientSecret()));
        String token = svc.token("erp-sync", r.clientSecret()).token();
        env.clock.advance(Duration.ofDays(11));
        assertThrows(PlatformException.Unauthorized.class, () -> svc.token("erp-sync", r.clientSecret()));
        assertThrows(PlatformException.Unauthorized.class, () -> env.authenticate(token));
    }

    @Test void emergencyAccessNeedsAnotherApproverAndEndsByItself() {
        env.admin();
        role("FIREFIGHTER", "fi.journal.post", "fi.journal.read");
        Principal ann = env.user("ann", List.of(), Map.of());
        Principal bob = env.user("bob", List.of(), Map.of());
        Principal carl = env.user("carl", List.of(), Map.of());
        assertThrows(PlatformException.Conflict.class, () -> ff.request("FIREFIGHTER", 30, "Month-end posting is stuck, ticket INC-1234", ann));
        on(FirefighterService.ENABLED, true);
        on(FirefighterService.ROLES, List.of("FIREFIGHTER"));
        assertThrows(PlatformException.Invalid.class, () -> ff.request("ADMIN", 30, "Month-end posting is stuck, ticket INC-1234", ann));
        assertThrows(PlatformException.Invalid.class, () -> ff.request("FIREFIGHTER", 30, "short", ann));
        assertThrows(PlatformException.Invalid.class, () -> ff.request("FIREFIGHTER", 4000, "Month-end posting is stuck, ticket INC-1234", ann));
        FirefighterService.View v = ff.request("FIREFIGHTER", 30, "Month-end posting is stuck, ticket INC-1234", ann);
        assertThrows(PlatformException.Conflict.class, () -> ff.request("FIREFIGHTER", 30, "Month-end posting is stuck, ticket INC-1234", ann));
        assertFalse(env.authenticate(env.iam.login("ann", TestEnv.PW).token()).has("fi.journal.post"), "a request alone grants nothing");
        assertThrows(PlatformException.Forbidden.class, () -> ff.approve(v.id(), ann));
        ff.approve(v.id(), bob);
        assertTrue(env.authenticate(env.iam.login("ann", TestEnv.PW).token()).has("fi.journal.post"));
        assertFalse(env.authenticate(env.iam.login("carl", TestEnv.PW).token()).has("fi.journal.post"));
        env.clock.advance(Duration.ofMinutes(31));
        assertFalse(env.iam.principalOf(env.iamStore.userByUsername("ann").orElseThrow()).has("fi.journal.post"), "over: no job needed");
        assertEquals("EXPIRED", ff.list("ann", null).get(0).status());
        // review: not the holder, not the approver
        assertThrows(PlatformException.Forbidden.class, () -> ff.review(v.id(), true, "ok", ann));
        assertThrows(PlatformException.Forbidden.class, () -> ff.review(v.id(), true, "ok", bob));
        assertEquals("REVIEWED", ff.review(v.id(), true, "Matches INC-1234", carl).status());
    }

    @Test void endingEarlyAndWithdrawnRoleStopTheAccessAndActivityIsListed() {
        env.admin();
        role("FIREFIGHTER", "fi.journal.post");
        on(FirefighterService.ENABLED, true);
        on(FirefighterService.ROLES, List.of("FIREFIGHTER"));
        Principal ann = env.user("ann", List.of(), Map.of());
        Principal bob = env.user("bob", List.of(), Map.of());
        FirefighterService.View v = ff.request("FIREFIGHTER", 30, "Month-end posting is stuck, ticket INC-1234", ann);
        ff.approve(v.id(), bob);
        Instant during = env.clock.instant().plus(Duration.ofMinutes(5));
        audited.add(new AuditReader.Entry(1, during, "ann", "fi", "JOURNAL_POSTED", "journal", "J1", null, null, null));
        audited.add(new AuditReader.Entry(2, during, "someone", "fi", "JOURNAL_POSTED", "journal", "J2", null, null, null));
        audited.add(new AuditReader.Entry(3, during.plus(Duration.ofHours(5)), "ann", "fi", "JOURNAL_POSTED", "journal", "J3", null, null, null));
        env.clock.advance(Duration.ofMinutes(10));
        assertEquals(1, ff.activity(v.id()).size(), "only ann, only inside the window");
        ff.end(v.id(), ann);
        assertFalse(env.iam.principalOf(env.iamStore.userByUsername("ann").orElseThrow()).has("fi.journal.post"));
        assertEquals("ENDED", ff.list("ann", null).get(0).status());
        FirefighterService.View w = ff.request("FIREFIGHTER", 30, "Second incident needs the same access again", ann);
        ff.approve(w.id(), bob);
        on(FirefighterService.ROLES, List.of());
        assertFalse(env.iam.principalOf(env.iamStore.userByUsername("ann").orElseThrow()).has("fi.journal.post"), "taking the role off the list takes the power away");
    }

    @Test void scimCreatesFindsAndSwitchesOffButNeverDeletesAndNeverMakesAdmin() {
        env.admin();
        env.iam.createRole("SCIM_SALES", "Sales", "", "admin");
        ScimService scim = new ScimService(env.iam, cfg);
        Principal svcUser = TestEnv.principal("svc:idp", Set.of("iam.scim.provision"), Map.of());
        assertThrows(PlatformException.Conflict.class, () -> scim.list(null), "off by default");
        on(ScimService.ENABLED, true);
        on(ScimService.GROUP_ROLES, List.of("Sales Team=SCIM_SALES", "Everyone=ADMIN"));
        Map<String, Object> made = scim.create(Map.of("userName", "Nina.Demo", "displayName", "Nina Demo", "emails", List.of(Map.of("value", "nina@example.invalid")), "groups", List.of(Map.of("display", "Sales Team"), Map.of("display", "Unmapped"))), svcUser);
        assertEquals("nina.demo", made.get("userName"));
        String id = (String) made.get("id");
        assertEquals(List.of("SCIM_SALES"), env.iam.users().stream().filter(u -> u.id().equals(id)).findFirst().orElseThrow().roles(), "only mapped groups give roles");
        assertThrows(PlatformException.Invalid.class, () -> scim.create(Map.of("userName", "boss2", "groups", List.of("Everyone")), svcUser), "never ADMIN");
        assertThrows(PlatformException.Conflict.class, () -> scim.create(Map.of("userName", "nina.demo"), svcUser), "exists");
        assertEquals(1, scim.list("userName eq \"nina.demo\"").get("totalResults"));
        assertThrows(PlatformException.Invalid.class, () -> scim.list("displayName eq \"x\""));
        assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login("nina.demo", "anything-at-all-1A!"), "nobody knows the password");
        scim.patch(id, Map.of("Operations", List.of(Map.of("op", "replace", "path", "active", "value", false))), svcUser);
        assertFalse((Boolean) scim.get(id).get("active"));
        assertThrows(PlatformException.Invalid.class, () -> scim.patch(id, Map.of("Operations", List.of(Map.of("op", "replace", "path", "roles", "value", "ADMIN"))), svcUser));
        scim.deactivate(id, svcUser);
        assertTrue(scim.get(id) != null, "still there");
    }
}
