package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.app.StartupGuard;
import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

/**
 * WP-12 items 1 and 2 at the seams real Spring calls: the @Bean factories of JwtConfig and IamConfig and the StartupGuard constructor.
 * They are invoked directly (no Spring); that Spring invokes them and aborts the context on the exception is what only a real boot proves.
 */
class SecretStartupTest {
    static final String JWT = DeploymentGuardTestSecrets.JWT, MFA = DeploymentGuardTestSecrets.MFA;
    static final SecretRefs NO_REFS = ref -> Optional.empty();

    @Test void signingKeyIsRequiredOutsideDevAndRandomInDev() {
        assertThrows(IllegalStateException.class, () -> JwtConfig.signingKey("", Set.of("prod")));
        assertThrows(IllegalStateException.class, () -> JwtConfig.signingKey("too-short", Set.of()));
        SecretKey k = JwtConfig.signingKey(JWT, Set.of("prod"));
        assertEquals(JWT.length(), k.getEncoded().length);
        SecretKey r1 = JwtConfig.signingKey("", Set.of("dev")), r2 = JwtConfig.signingKey("", Set.of("dev"));
        assertFalse(java.util.Arrays.equals(r1.getEncoded(), r2.getEncoded()), "dev: a fresh random key per start");
    }

    @Test void mfaKeyIsRequiredOutsideDevAndTheDerivedFallbackIsDevOnly() {
        assertThrows(IllegalStateException.class, () -> IamConfig.secretCipher("", JWT, Set.of("prod")), "no derivation from JWT_SECRET in prod");
        assertThrows(IllegalStateException.class, () -> IamConfig.secretCipher("", "", Set.of()));
        SecretCipher c = IamConfig.secretCipher(MFA, JWT, Set.of("prod"));
        assertEquals("seed", new String(c.decrypt(c.encrypt("seed".getBytes(java.nio.charset.StandardCharsets.UTF_8))), java.nio.charset.StandardCharsets.UTF_8));
        IamConfig.secretCipher("", JWT, Set.of("dev"));
        IamConfig.secretCipher("", "", Set.of("dev"));
    }

    @Test void startupGuardThrowsForAMissingSecretInProdAndPassesInDev() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new StartupGuard("json-logs", "local", "", MFA, 1, false, "skip", false, "", NO_REFS));
        assertTrue(e.getMessage().contains("JWT_SECRET is not set"));
        new StartupGuard("dev", "local", "", "", 1, false, "on-start", false, "", NO_REFS);
        new StartupGuard("json-logs", "local", JWT, MFA, 1, false, "only", false, "", NO_REFS);
    }

    @Test void startupGuardRefusesLocalAuthWithSeveralReplicas() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new StartupGuard("", "local", JWT, MFA, 2, false, "skip", false, "", NO_REFS));
        assertTrue(e.getMessage().contains("single replica"));
        new StartupGuard("", "oidc", JWT, MFA, 2, false, "skip", false, "", NO_REFS);
    }

    @Test void secretReferencesAreResolvedAndAnUnresolvableOneFailsClosed() {
        Map<String, String> store = Map.of("env:JWT_X", JWT, "aws-sm:av/mfa", MFA);
        SecretRefs refs = ref -> Optional.ofNullable(store.get(ref));
        new StartupGuard("", "oidc", "env:JWT_X", "aws-sm:av/mfa", 1, false, "skip", false, "", refs);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new StartupGuard("dev", "oidc", "env:MISSING", MFA, 1, false, "skip", false, "", refs));
        assertTrue(e.getMessage().contains("cannot be resolved"), "even in dev an explicit reference that does not resolve is refused: " + e.getMessage());
        assertFalse(e.getMessage().contains("MISSING"), "the reference name after the scheme is not echoed");
        assertEquals("plain-value", SecretRefs.resolveConfigured(refs, "X", "plain-value"), "literals injected by the environment are used as they are");
        assertEquals("", SecretRefs.resolveConfigured(refs, "X", ""));
    }

    @Test void theGuardAndTheFactoriesAgreeOnWhatAcceptableMeans() {
        for (String s : new String[] {"", "x", "a".repeat(40), JWT}) {
            boolean guardOk = DeploymentGuard.secretProblem("S", s) == null;
            boolean factoryOk;
            try { JwtConfig.signingKey(s, Set.of("prod")); factoryOk = true; } catch (IllegalStateException e) { factoryOk = false; }
            assertEquals(guardOk, factoryOk, "secret '" + s.length() + " chars'");
        }
    }
}

/** Test-only constants (random-looking, not used anywhere). */
final class DeploymentGuardTestSecrets {
    static final String JWT = "J7f3kQ9xLm2Vb8Zt4Ry6Wc1Nd5Hp0GsA", MFA = "M2q8Ve4Tn7Xb1Kc9Dz3Fy6Lp0Rw5Hs8U";
    private DeploymentGuardTestSecrets() {}
}
