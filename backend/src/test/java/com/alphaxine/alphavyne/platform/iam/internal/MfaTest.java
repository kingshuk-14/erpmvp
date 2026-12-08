package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.testsupport.TestJwt;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** A-09: TOTP (RFC 6238), recovery codes, lockout, the mandatory-MFA policy, IdP-asserted MFA and the password policy. */
class MfaTest {
    private final TestEnv env = TestEnv.withMfa();

    // ---- TOTP primitives ------------------------------------------------------------------------------------

    @Test void rfc6238Vectors() {
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);   // RFC 6238 appendix B (SHA-1), last 6 digits of the 8-digit values
        long[][] t = {{59, 287082}, {1111111109L, 81804}, {1111111111L, 50471}, {1234567890L, 5924}, {2000000000L, 279037}, {20000000000L, 353130}};
        for (long[] v : t) assertEquals(String.format("%06d", v[1]), Totp.code(secret, Totp.stepAt(v[0])), "T=" + v[0]);
    }

    @Test void verifyWindowAndReplayProtection() {
        byte[] s = Totp.newSecret();
        long now = 1_700_000_000L, step = Totp.stepAt(now);
        assertEquals(step, Totp.verify(s, Totp.code(s, step), now, 1, 0));
        assertEquals(step - 1, Totp.verify(s, Totp.code(s, step - 1), now, 1, 0));            // one step of drift each way
        assertEquals(-1, Totp.verify(s, Totp.code(s, step - 2), now, 1, 0));
        assertEquals(-1, Totp.verify(s, Totp.code(s, step), now, 1, step));                    // already used: replay refused
        assertEquals(step, Totp.verify(s, " " + Totp.code(s, step).substring(0, 3) + " " + Totp.code(s, step).substring(3), now, 1, step - 1));
        for (String bad : new String[] {null, "", "12345", "1234567", "abcdef"}) assertEquals(-1, Totp.verify(s, bad, now, 1, 0));
    }

    @Test void base32RoundTripsAndUriIsWellFormed() {
        byte[] s = Totp.newSecret();
        assertEquals(new String(s, StandardCharsets.ISO_8859_1), new String(Totp.fromBase32(Totp.base32(s)), StandardCharsets.ISO_8859_1));
        String uri = Totp.uri("Alpha Vyne", "a@b", s);
        assertTrue(uri.startsWith("otpauth://totp/Alpha%20Vyne:a%40b?secret=" + Totp.base32(s)) && uri.contains("period=30") && uri.contains("digits=6"));
    }

    @Test void seedsAreEncryptedAtRest() {
        SecretCipher c = new SecretCipher("k".repeat(32));
        byte[] s = Totp.newSecret();
        String enc = c.encrypt(s);
        assertFalse(enc.contains(Totp.base32(s)));
        assertEquals(Totp.base32(s), Totp.base32(c.decrypt(enc)));
        assertThrows(IllegalStateException.class, () -> new SecretCipher("z".repeat(32)).decrypt(enc));
        String tampered = enc.substring(0, enc.length() - 4) + (enc.endsWith("AAAA") ? "BBBB" : "AAAA");
        assertThrows(IllegalStateException.class, () -> c.decrypt(tampered));
        assertThrows(IllegalArgumentException.class, () -> new SecretCipher("short"));
    }

    // ---- local sign-in flow ----------------------------------------------------------------------------------

    private IamService.LoginResult login(String user) { return env.iam.login(user, TestEnv.PW); }

    private void makeAdmin() { env.iam.createUser(new IamService.NewUser("admin", "Admin", null, TestEnv.PW, List.of("ADMIN"), Map.of()), "test"); }

    private String code(String secretBase32) { return Totp.code(Totp.fromBase32(secretBase32), Totp.stepAt(env.clock.instant().getEpochSecond())); }

    private static void unauthorized(Runnable r) { assertThrows(PlatformException.Unauthorized.class, r::run); }

    @Test void passwordAloneNeverGivesASessionAndTheChallengeTokenIsNotABearerToken() {
        makeAdmin();
        IamService.LoginResult r = login("admin");
        assertTrue(r.mfaRequired() && r.enrolmentRequired());
        assertNull(r.token());
        unauthorized(() -> env.authenticate(r.mfaToken()));                         // a challenge is not a session
        unauthorized(() -> env.mfa.verify(r.mfaToken(), "123456", null));          // nothing enrolled yet
        assertEquals(1, env.audit.count("MFA_CHALLENGE"));
    }

    @Test void enrolConfirmGivesRecoveryCodesAndASessionWithAmr() {
        makeAdmin();
        String ch = login("admin").mfaToken();
        MfaService.Enrolment e = env.mfa.enrol(ch);
        assertTrue(e.otpauthUri().contains("secret=" + e.secret()));
        unauthorized(() -> env.mfa.confirmEnrol(ch, "000000"));                      // wrong code does not enrol
        MfaService.Confirmed c = env.mfa.confirmEnrol(ch, code(e.secret()));
        assertEquals(10, c.recoveryCodes().size());
        assertEquals(10, c.recoveryCodes().stream().distinct().count());
        assertNotNull(c.login().token());
        assertEquals("admin", env.authenticate(c.login().token()).username());
        assertEquals(List.of("pwd", "otp"), IamService.amrOf(env.decoder.decode(c.login().token()).getClaims()));
        assertThrows(PlatformException.Conflict.class, () -> env.mfa.enrol(ch));      // already enrolled
        assertTrue(env.mfa.status(c.login().principal().userId(), c.login().principal().permissions()).enrolled());
    }

    @Test void secondSignInNeedsAFreshCodeAndReplayIsRefused() {
        makeAdmin();
        MfaService.Enrolment e = env.mfa.enrol(login("admin").mfaToken());
        String used = code(e.secret());
        env.mfa.confirmEnrol(login("admin").mfaToken(), used);
        IamService.LoginResult r = login("admin");
        assertTrue(r.mfaRequired() && !r.enrolmentRequired());
        unauthorized(() -> env.mfa.verify(r.mfaToken(), used, null));                // same time step: replay
        env.clock.advance(Duration.ofSeconds(31));
        IamService.LoginResult ok = env.mfa.verify(r.mfaToken(), code(e.secret()), null);
        assertNotNull(ok.token());
        assertEquals(1, env.audit.count("LOGIN") - 1);                               // enrol login + this one
    }

    @Test void recoveryCodesWorkOnceAndCanBeRegenerated() {
        makeAdmin();
        MfaService.Enrolment e = env.mfa.enrol(login("admin").mfaToken());
        MfaService.Confirmed c = env.mfa.confirmEnrol(login("admin").mfaToken(), code(e.secret()));
        String rc = c.recoveryCodes().get(0);
        IamService.LoginResult r = login("admin");
        assertNotNull(env.mfa.verify(r.mfaToken(), null, rc.toLowerCase().replace("-", "")).token());   // case/dash insensitive
        unauthorized(() -> env.mfa.verify(login("admin").mfaToken(), null, rc));                          // spent
        assertEquals(9, env.mfa.status(c.login().principal().userId(), c.login().principal().permissions()).recoveryCodesLeft());
        env.clock.advance(Duration.ofSeconds(31));
        List<String> fresh = env.mfa.regenerateRecoveryCodes(c.login().principal().userId(), code(e.secret()));
        assertEquals(10, fresh.size());
        unauthorized(() -> env.mfa.verify(login("admin").mfaToken(), null, c.recoveryCodes().get(1)));    // old set is void
        assertEquals(1, env.audit.count("MFA_RECOVERY_CODE_USED"));
    }

    @Test void wrongCodesLockTheAccountLikeWrongPasswords() {
        makeAdmin();
        MfaService.Enrolment e = env.mfa.enrol(login("admin").mfaToken());
        env.mfa.confirmEnrol(login("admin").mfaToken(), code(e.secret()));
        String ch = login("admin").mfaToken();
        for (int i = 0; i < 5; i++) unauthorized(() -> env.mfa.verify(ch, "000000", null));
        env.clock.advance(Duration.ofSeconds(31));
        unauthorized(() -> env.mfa.verify(ch, code(e.secret()), null));              // right code, but locked
        unauthorized(() -> login("admin").mfaToken());                                // password sign-in is locked too
        env.clock.advance(Duration.ofMinutes(16));
        assertNotNull(env.mfa.verify(login("admin").mfaToken(), code(e.secret()), null).token());
        assertEquals(5, env.audit.count("MFA_FAILED"));
    }

    @Test void policyIsDefaultOnButAdministratorsCannotBeExempted() {
        makeAdmin();
        env.iam.createUser(new IamService.NewUser("viewer", "Viewer", null, TestEnv.PW, List.of("FINANCE_VIEWER"), Map.of()), "test");
        assertTrue(env.policy.view().items().stream().filter(i -> i.key().equals("mfa.required_for_all")).findFirst().orElseThrow().isDefault());
        assertTrue(login("viewer").mfaRequired());                                    // default ON for everybody
        env.policy.update(Map.of("mfa.required_for_all", "false"), "admin");
        assertNotNull(login("viewer").token());                                       // a non-admin can be exempted
        assertTrue(login("admin").mfaRequired());                                     // an administrator cannot
        assertEquals(1, env.audit.count("SECURITY_POLICY_CHANGED"));
    }

    @Test void administratorResetsALostDeviceAndTheUserEnrolsAgain() {
        makeAdmin();
        MfaService.Enrolment e = env.mfa.enrol(login("admin").mfaToken());
        MfaService.Confirmed c = env.mfa.confirmEnrol(login("admin").mfaToken(), code(e.secret()));
        env.mfa.reset(c.login().principal().userId(), "someone");
        assertTrue(login("admin").enrolmentRequired());
        assertEquals(1, env.audit.count("MFA_RESET"));
    }

    // ---- password policy ---------------------------------------------------------------------------------------

    @Test void passwordPolicyMinLengthHistoryAndValidation() {
        makeAdmin();
        env.policy.update(Map.of("password.min_length", "16", "password.history", "5"), "admin");
        assertThrows(PlatformException.Invalid.class, () -> env.iam.createUser(new IamService.NewUser("shorty", "S", null, "only-15-chars-x", List.of(), Map.of()), "t"));
        String id = env.iam.users().get(0).id();
        String[] p = {"first-long-password-1", "second-long-password-2", "third-long-password-3", "fourth-long-password-4", "fifth-long-password-5", "sixth-long-password-6"};
        for (int i = 0; i < 5; i++) env.iam.resetPassword(id, p[i], "t");
        for (int i = 0; i < 5; i++) { int k = i; assertThrows(PlatformException.Invalid.class, () -> env.iam.resetPassword(id, p[k], "t")); }   // all within the last 5
        env.iam.resetPassword(id, p[5], "t");
        env.iam.resetPassword(id, p[0], "t");                                                         // p[0] has aged out of the history of 5
        assertThrows(PlatformException.Invalid.class, () -> env.iam.changePassword(id, "wrong-current-pw", p[2]));
        env.iam.changePassword(id, p[0], "seventh-long-password-7");
        assertThrows(PlatformException.Invalid.class, () -> env.policy.update(Map.of("password.min_length", "3"), "a"));
        assertThrows(PlatformException.Invalid.class, () -> env.policy.update(Map.of("lockout.minutes", "x", "nope.key", "1"), "a"));
        assertFalse(env.policy.view().items().stream().filter(i -> i.key().equals("password.min_length")).findFirst().orElseThrow().isDefault());
    }

    @Test void lockoutThresholdIsConfigurable() {
        makeAdmin();
        env.policy.update(Map.of("lockout.max_failed", "3", "lockout.minutes", "15"), "admin");
        for (int i = 0; i < 3; i++) unauthorized(() -> env.iam.login("admin", "wrong-password-xx"));
        assertTrue(env.iam.users().get(0).locked());
        env.clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        assertFalse(env.iam.users().get(0).locked());
    }

    // ---- IdP-asserted MFA (OIDC) ------------------------------------------------------------------------------

    private TestEnv oidcEnv(KeyPair kp) {
        TestEnv[] h = new TestEnv[1];
        java.time.Clock lazy = new java.time.Clock() {
            public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
            public java.time.Clock withZone(java.time.ZoneId z) { return this; }
            public java.time.Instant instant() { return h[0].clock.instant(); }
        };
        NimbusJwtDecoder d = NimbusJwtDecoder.withPublicKey((RSAPublicKey) kp.getPublic()).signatureAlgorithm(SignatureAlgorithm.RS256).build();
        d.setJwtValidator(IamJwtValidators.oidc("https://idp.example", "alphavyne", lazy));
        h[0] = new TestEnv(d, true, null);
        return h[0];
    }

    private String idToken(TestEnv e, KeyPair kp, String user, Map<String, Object> extra) {
        long now = e.clock.instant().getEpochSecond();
        Map<String, Object> c = TestJwt.claims("https://idp.example", "s-" + user, user, now, now + 300);
        c.put("aud", "alphavyne");
        c.putAll(extra);
        return TestJwt.rs256(kp.getPrivate(), "k", c);
    }

    @Test void oidcLoginsNeedTheIdentityProviderToAssertMfa() {
        KeyPair kp = TestJwt.rsa();
        TestEnv e = oidcEnv(kp);
        unauthorized(() -> e.authenticate(idToken(e, kp, "erin", Map.of())));                                   // no amr
        unauthorized(() -> e.authenticate(idToken(e, kp, "erin", Map.of("amr", List.of("pwd")))));              // password only
        assertEquals("erin", e.authenticate(idToken(e, kp, "erin", Map.of("amr", List.of("pwd", "otp")))).username());
        assertEquals("erin", e.authenticate(idToken(e, kp, "erin", Map.of("amr", List.of("mfa")))).username());
        assertEquals(2, e.audit.count("MFA_NOT_ASSERTED"));
        assertThrows(PlatformException.NotFound.class, () -> e.mfa.enrol("x"));                                 // local MFA is off in OIDC mode
    }
}
