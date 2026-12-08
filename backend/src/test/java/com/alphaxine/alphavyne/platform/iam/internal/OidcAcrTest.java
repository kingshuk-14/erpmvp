package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-12 (A-61): with acr values configured the IdP assertion must be an acr (step-up); the fixed amr list applies only when no acr is configured. */
class OidcAcrTest {
    private final TestEnv env = new TestEnv();

    private IamService svc(List<String> acr) {
        AuthSettings s = new AuthSettings("oidc", 12, 5, Duration.ofMinutes(15), true, "preferred_username", AuthSettings.DEFAULT_MFA_AMR, acr, "AlphaVyne");
        return new IamService(env.iamStore, new PasswordHasher(1000), env.tokens, s, env.audit, env.clock, env.policy, env.gate, env.secStore);
    }

    @Test void withoutConfiguredAcrTheAmrListDecides() {
        IamService i = svc(List.of());
        assertTrue(i.mfaAsserted(Map.of("amr", List.of("pwd", "otp"))));
        assertFalse(i.mfaAsserted(Map.of("amr", List.of("pwd"))));
        assertFalse(i.mfaAsserted(Map.of("acr", "anything")));
    }

    @Test void withConfiguredAcrAnAmrAloneIsNotEnough() {
        IamService i = svc(List.of("urn:example:acr:2fa"));
        assertFalse(i.mfaAsserted(Map.of("amr", List.of("pwd", "otp"))), "a generic amr must not satisfy a configured step-up acr");
        assertFalse(i.mfaAsserted(Map.of("acr", "urn:example:acr:1fa", "amr", List.of("mfa"))));
        assertTrue(i.mfaAsserted(Map.of("acr", "urn:example:acr:2fa")));
        assertTrue(i.mfaAsserted(Map.of("acr", "urn:example:acr:2fa", "amr", List.of("pwd"))));
    }
}
