package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.testsupport.TestJwt;
import java.security.KeyPair;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IamServiceTest {
    private final TestEnv env = new TestEnv();

    private static void unauthorized(Runnable r) { assertThrows(PlatformException.Unauthorized.class, r::run); }

    @Test void adminHoldsEveryCataloguePermissionAndScopes() {
        Principal a = env.admin();
        assertEquals(env.iamStore.permissions().size(), a.permissions().size());
        assertTrue(a.has("iam.user.create") && a.has("fi.journal.post") && a.has("admin.console.access"));
        assertTrue(a.unrestricted("COMPANY_CODE") && a.canAccess("PLANT", "1010"));
    }

    @Test void loginSucceedsAndIsAudited() {
        env.admin();
        IamService.LoginResult r = env.iam.login("ADMIN", TestEnv.PW);   // usernames are case-insensitive
        assertEquals("admin", r.principal().username());
        assertTrue(env.audit.count("LOGIN") >= 1);
        assertEquals("admin", env.authenticate(r.token()).username());
    }

    @Test void badCredentialsGiveTheSameAnswerForUnknownAndKnownUsers() {
        env.admin();
        PlatformException a = assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login("admin", "wrong-password-xx"));
        PlatformException b = assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login("nobody", "wrong-password-xx"));
        PlatformException c = assertThrows(PlatformException.Unauthorized.class, () -> env.iam.login(null, null));
        assertEquals(a.getMessage(), b.getMessage());
        assertEquals(a.getMessage(), c.getMessage());
        assertEquals(3, env.audit.count("LOGIN_FAILED"));
    }

    @Test void accountLocksAfterFiveFailuresAndUnlocksAfterTheWindow() {
        env.admin();
        for (int i = 0; i < 5; i++) unauthorized(() -> env.iam.login("admin", "wrong-password-xx"));
        unauthorized(() -> env.iam.login("admin", TestEnv.PW));            // correct password, but locked
        assertTrue(env.iam.users().get(0).locked());
        env.clock.advance(Duration.ofMinutes(16));
        assertNotNull(env.iam.login("admin", TestEnv.PW));                 // window passed
        assertFalse(env.iam.users().get(0).locked());
    }

    @Test void inactiveUsersCannotLoginAndTheirTokensStopWorking() {
        env.admin();
        env.user("bob", List.of("FINANCE_VIEWER"), Map.of());
        String token = env.iam.login("bob", TestEnv.PW).token();
        String id = env.iam.users().stream().filter(u -> u.username().equals("bob")).findFirst().orElseThrow().id();
        env.iam.updateUser(id, new IamService.UserUpdate(null, null, false, null, null), "admin");
        unauthorized(() -> env.iam.login("bob", TestEnv.PW));
        unauthorized(() -> env.authenticate(token));
    }

    @Test void expiredAndForgedTokensAreRejected() {
        env.admin();
        String t = env.iam.login("admin", TestEnv.PW).token();
        env.clock.advance(Duration.ofHours(9));
        unauthorized(() -> env.authenticate(t));
        unauthorized(() -> env.authenticate("junk"));
    }

    @Test void createUserValidatesEverythingAtOnce() {
        env.admin();
        PlatformException e = assertThrows(PlatformException.Invalid.class, () -> env.iam.createUser(
                new IamService.NewUser("Bad Name!", "", "not-an-email", "short", List.of("NOPE"), Map.of("GALAXY", List.of("x"))), "admin"));
        assertTrue(e.errors().size() >= 6, e.errors().toString());
        assertThrows(PlatformException.Conflict.class, () -> env.iam.createUser(
                new IamService.NewUser("admin", "Dup", null, TestEnv.PW, List.of(), Map.of()), "admin"));
        PlatformException pw = assertThrows(PlatformException.Invalid.class, () -> env.iam.createUser(
                new IamService.NewUser("carol", "Carol", null, "carol-is-my-password", List.of(), Map.of()), "admin"));
        assertTrue(pw.getMessage().contains("username"));
    }

    @Test void passwordsAreStoredHashedNeverInTheClear() {
        env.admin();
        String stored = env.iamStore.userByUsername("admin").orElseThrow().passwordHash();
        assertTrue(stored.startsWith("pbkdf2-sha256$"));
        assertFalse(stored.contains(TestEnv.PW));
        assertFalse(env.audit.events.toString().contains(TestEnv.PW));
    }

    @Test void theLastActiveAdministratorCannotBeRemovedOrDeactivated() {
        env.admin();
        String id = env.iam.users().get(0).id();
        assertThrows(PlatformException.Invalid.class, () -> env.iam.updateUser(id, new IamService.UserUpdate(null, null, null, List.of("FINANCE_USER"), null), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> env.iam.updateUser(id, new IamService.UserUpdate(null, null, false, null, null), "admin"));
        env.user("admin2", List.of("ADMIN"), Map.of());
        env.iam.updateUser(id, new IamService.UserUpdate(null, null, null, List.of("FINANCE_USER"), null), "admin2");   // now allowed
    }

    @Test void changingARolePermissionTakesEffectOnTheNextRequest() {
        env.admin();
        env.user("fin", List.of("FINANCE_VIEWER"), Map.of());
        String token = env.iam.login("fin", TestEnv.PW).token();
        assertFalse(env.authenticate(token).has("fi.journal.post"));
        List<String> perms = new java.util.ArrayList<>(env.iam.roles().stream().filter(r -> r.code().equals("FINANCE_VIEWER")).findFirst().orElseThrow().permissions());
        perms.add("fi.journal.post");
        env.iam.setRolePermissions("FINANCE_VIEWER", perms, "admin");
        assertTrue(env.authenticate(token).has("fi.journal.post"));
        var ev = env.audit.events.stream().filter(x -> x.action().equals("ROLE_PERMISSIONS_CHANGED")).findFirst().orElseThrow();
        assertEquals("added 1, removed 0", ev.detail());
        assertNotNull(ev.before());
        assertNotNull(ev.after());
    }

    @Test void roleEditingRules() {
        env.admin();
        assertThrows(PlatformException.Invalid.class, () -> env.iam.setRolePermissions("ADMIN", List.of(), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> env.iam.setRolePermissions("FINANCE_USER", List.of("made.up.permission"), "admin"));
        assertThrows(PlatformException.NotFound.class, () -> env.iam.setRolePermissions("NOPE", List.of(), "admin"));
        env.iam.createRole("PURCHASER", "Purchaser", "", "admin");
        assertThrows(PlatformException.Conflict.class, () -> env.iam.createRole("PURCHASER", "Again", "", "admin"));
        assertThrows(PlatformException.Invalid.class, () -> env.iam.createRole("bad code", "x", "", "admin"));
    }

    @Test void resetPasswordRequiresPolicyAndClearsLock() {
        env.admin();
        env.user("dave", List.of(), Map.of());
        String id = env.iam.users().stream().filter(u -> u.username().equals("dave")).findFirst().orElseThrow().id();
        for (int i = 0; i < 5; i++) unauthorized(() -> env.iam.login("dave", "nope-nope-nope-1"));
        assertThrows(PlatformException.Invalid.class, () -> env.iam.resetPassword(id, "short", "admin"));
        env.iam.resetPassword(id, "a-brand-new-password", "admin");
        assertNotNull(env.iam.login("dave", "a-brand-new-password"));
        assertEquals(1, env.audit.count("PASSWORD_RESET"));
    }

    @Test void defaultRolesComeFromTheCatalogueAndAreNotOverwrittenBySecondSync() {
        var viewer = env.iam.roles().stream().filter(r -> r.code().equals("FINANCE_VIEWER")).findFirst().orElseThrow();
        assertTrue(viewer.permissions().contains("fi.report.read"));
        assertFalse(viewer.permissions().contains("fi.journal.post"));
        env.iam.setRolePermissions("FINANCE_VIEWER", List.of("fi.account.read"), "admin");
        env.sync.sync();
        var again = env.iam.roles().stream().filter(r -> r.code().equals("FINANCE_VIEWER")).findFirst().orElseThrow();
        assertEquals(List.of("fi.account.read"), again.permissions());     // admin's edit survives a restart
    }

    // ---- OIDC mode ---------------------------------------------------------------------------------------------

    private TestEnv oidcEnv(boolean autoProvision, KeyPair kp) {
        TestEnv[] holder = new TestEnv[1];
        java.time.Clock lazyClock = new java.time.Clock() {
            public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
            public java.time.Clock withZone(java.time.ZoneId z) { return this; }
            public java.time.Instant instant() { return holder[0].clock.instant(); }
        };
        NimbusJwtDecoder d = NimbusJwtDecoder.withPublicKey((java.security.interfaces.RSAPublicKey) kp.getPublic())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        d.setJwtValidator(IamJwtValidators.oidc("https://idp.example", "alphavyne", lazyClock));
        holder[0] = new TestEnv(d, autoProvision);
        return holder[0];
    }

    private String idToken(TestEnv e, KeyPair kp, String user) {
        long now = e.clock.instant().getEpochSecond();
        Map<String, Object> c = TestJwt.claims("https://idp.example", "s-" + user, user, now, now + 300);
        c.put("aud", "alphavyne"); c.put("name", "Display " + user); c.put("email", user + "@example.com");
        return TestJwt.rs256(kp.getPrivate(), "k", c);
    }

    @Test void oidcFirstSignInProvisionsAUserWithNoRoles() {
        KeyPair kp = TestJwt.rsa();
        TestEnv e = oidcEnv(true, kp);
        Principal p = e.authenticate(idToken(e, kp, "erin"));
        assertEquals("erin", p.username());
        assertTrue(p.permissions().isEmpty());                 // nothing until an administrator grants roles
        assertEquals("OIDC", e.iamStore.userByUsername("erin").orElseThrow().authSource());
        assertEquals(1, e.audit.count("USER_PROVISIONED"));
        assertEquals(p.userId(), e.authenticate(idToken(e, kp, "erin")).userId());   // second sign-in reuses it
    }

    @Test void oidcWithoutAutoProvisionRejectsUnknownIdentitiesAndLocalLoginIsOff() {
        KeyPair kp = TestJwt.rsa();
        TestEnv e = oidcEnv(false, kp);
        unauthorized(() -> e.authenticate(idToken(e, kp, "frank")));
        assertThrows(PlatformException.NotFound.class, () -> e.iam.login("admin", TestEnv.PW));
        unauthorized(() -> e.authenticate(TestJwt.rs256(TestJwt.rsa().getPrivate(), "k", Map.of("iss", "https://idp.example", "exp", 9999999999L))));
    }
}
