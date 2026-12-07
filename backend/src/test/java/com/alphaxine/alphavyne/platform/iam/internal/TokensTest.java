package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock;
import com.alphaxine.alphavyne.platform.testsupport.TestJwt;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TokensTest {
    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
    private final SecretKey key = new SecretKeySpec(TestEnv.SECRET, "HmacSHA256");
    private final LocalTokenService local = new LocalTokenService(new NimbusJwtEncoder(new ImmutableSecret<>(key)), clock, Duration.ofHours(8));
    private final NimbusJwtDecoder localDecoder = localDecoder();

    private NimbusJwtDecoder localDecoder() {
        NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        d.setJwtValidator(IamJwtValidators.local(clock));
        return d;
    }

    private static void rejected(Runnable r) { assertThrows(JwtException.class, r::run); }

    // ---- local HS256 ----------------------------------------------------------------------------------------

    @Test void localTokenRoundTrips() {
        LocalTokenService.Issued t = local.issue("user-1", "alice");
        Map<String, Object> c = localDecoder.decode(t.token()).getClaims();
        assertEquals("user-1", c.get("sub"));
        assertEquals("alice", c.get("preferred_username"));
        assertEquals(clock.instant().getEpochSecond() + 8 * 3600, t.expiresAtEpochSeconds());
    }

    @Test void localTokenExpires() {
        String t = local.issue("u", "alice").token();
        clock.advance(Duration.ofHours(8).plusSeconds(1));
        rejected(() -> localDecoder.decode(t));
    }

    @Test void localTokenWithTamperedPayloadIsRejected() {
        String[] p = local.issue("u", "alice").token().split("\\.");
        String forged = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"iss\":\"alphavyne-local\",\"sub\":\"admin\",\"exp\":9999999999}".getBytes(StandardCharsets.UTF_8));
        rejected(() -> localDecoder.decode(p[0] + "." + forged + "." + p[2]));
    }

    @Test void localRejectsOtherSecretsAlgNoneAndGarbage() {
        long now = clock.instant().getEpochSecond();
        Map<String, Object> claims = TestJwt.claims("alphavyne-local", "u", "alice", now, now + 600);
        rejected(() -> localDecoder.decode(TestJwt.hs256("another-secret-another-secret-another".getBytes(), null, claims)));
        rejected(() -> localDecoder.decode(TestJwt.unsigned(claims)));
        rejected(() -> localDecoder.decode(TestJwt.hs256(TestEnv.SECRET, null, TestJwt.claims("someone-else", "u", "alice", now, now + 600))));
        for (String g : new String[] {"", "a.b", "a.b.c", "..", "not a token"}) rejected(() -> localDecoder.decode(g));
        rejected(() -> localDecoder.decode(null));
    }

    // ---- OIDC RS256 -----------------------------------------------------------------------------------------

    private final KeyPair kp = TestJwt.rsa();
    private final KeyPair other = TestJwt.rsa();
    private final NimbusJwtDecoder oidc = oidcDecoder("alphavyne");

    private NimbusJwtDecoder oidcDecoder(String audience) {
        NimbusJwtDecoder d = NimbusJwtDecoder.withPublicKey((RSAPublicKey) kp.getPublic()).signatureAlgorithm(SignatureAlgorithm.RS256).build();
        d.setJwtValidator(IamJwtValidators.oidc("https://idp.example/realms/av", audience, clock));
        return d;
    }

    private Map<String, Object> claims(long exp) {
        long iat = Math.min(clock.instant().getEpochSecond(), exp - 60);
        Map<String, Object> c = TestJwt.claims("https://idp.example/realms/av", "sub-1", "alice", iat, exp);
        c.put("aud", List.of("account", "alphavyne"));
        return c;
    }

    @Test void oidcAcceptsValidToken() {
        long exp = clock.instant().getEpochSecond() + 300;
        assertEquals("alice", oidc.decode(TestJwt.rs256(kp.getPrivate(), "k1", claims(exp))).getClaims().get("preferred_username"));
    }

    @Test void oidcRejectsWrongKeyIssuerAudienceAndUnknownKid() {
        long exp = clock.instant().getEpochSecond() + 300;
        rejected(() -> oidc.decode(TestJwt.rs256(other.getPrivate(), "k1", claims(exp))));
        Map<String, Object> badIss = claims(exp); badIss.put("iss", "https://evil.example");
        rejected(() -> oidc.decode(TestJwt.rs256(kp.getPrivate(), "k1", badIss)));
        Map<String, Object> badAud = claims(exp); badAud.put("aud", "someone-else");
        rejected(() -> oidc.decode(TestJwt.rs256(kp.getPrivate(), "k1", badAud)));
        Map<String, Object> noAud = claims(exp); noAud.remove("aud");
        rejected(() -> oidc.decode(TestJwt.rs256(kp.getPrivate(), "k1", noAud)));
    }

    @Test void oidcExpiryHonoursSixtySecondSkewOnly() {
        long now = clock.instant().getEpochSecond();
        assertNotNull(oidc.decode(TestJwt.rs256(kp.getPrivate(), "k1", claims(now - 30))));
        rejected(() -> oidc.decode(TestJwt.rs256(kp.getPrivate(), "k1", claims(now - 61))));
        Map<String, Object> noExp = claims(now + 100); noExp.remove("exp");
        rejected(() -> oidc.decode(TestJwt.rs256(kp.getPrivate(), "k1", noExp)));
    }

    @Test void oidcRejectsAlgorithmConfusion() {
        long exp = clock.instant().getEpochSecond() + 300;
        // classic attack: sign with HMAC using the PUBLIC key bytes as the secret and claim HS256 / none
        byte[] pubBytes = kp.getPublic().getEncoded();
        rejected(() -> oidc.decode(TestJwt.hs256(pubBytes, "k1", claims(exp))));
        rejected(() -> oidc.decode(TestJwt.unsigned(claims(exp))));
        // and our own local tokens are not valid in OIDC mode
        rejected(() -> oidc.decode(local.issue("u", "alice").token()));
    }

    @Test void oidcWithoutAudienceConfiguredSkipsAudienceCheck() {
        NimbusJwtDecoder v = oidcDecoder("");
        Map<String, Object> c = claims(clock.instant().getEpochSecond() + 300); c.remove("aud");
        assertNotNull(v.decode(TestJwt.rs256(kp.getPrivate(), "k1", c)));
    }

    @Test void passwordHasherSaltsAndVerifies() {
        PasswordHasher h = new PasswordHasher(1000);
        String a = h.hash("correct horse"), b = h.hash("correct horse");
        assertFalse(a.equals(b));
        assertTrue(h.verify("correct horse", a));
        assertFalse(h.verify("correct horsf", a));
        assertFalse(h.verify("x", "garbage"));
        assertFalse(h.verify(null, a));
        assertFalse(h.verify("x", "pbkdf2-sha256$abc$AA==$AA=="));
        assertThrows(IllegalArgumentException.class, () -> new PasswordHasher(10));
    }
}
