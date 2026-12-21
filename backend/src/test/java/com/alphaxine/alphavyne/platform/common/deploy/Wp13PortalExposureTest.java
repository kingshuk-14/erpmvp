package com.alphaxine.alphavyne.platform.common.deploy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard.Settings;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-13: the process refuses to start outside dev when the portal is declared public and no WAF marker is configured. */
class Wp13PortalExposureTest {
    static final String JWT = "jwt-secret-with-many-distinct-characters-0123";
    static final String MFA = "mfa-key-with-many-distinct-characters-98765";

    static Settings s(Set<String> profiles, boolean exposed, String marker) { return new Settings(profiles, "oidc", JWT, MFA, 1, false, "skip", exposed, marker); }

    @Test void publicExposureWithoutAWafMarkerIsRefusedInProd() {
        for (String marker : new String[] {null, "", "   "}) {
            var v = DeploymentGuard.violations(s(Set.of("prod"), true, marker));
            assertEquals(1, v.size(), v.toString());
            assertTrue(v.get(0).contains("portal.public_exposure"));
            assertThrows(IllegalStateException.class, () -> DeploymentGuard.enforce(s(Set.of("prod"), true, marker)));
        }
        assertThrows(IllegalStateException.class, () -> DeploymentGuard.enforce(s(Set.of(), true, null)), "no profile at all is not dev");
    }

    @Test void aMarkerAllowsItAndNotExposedNeedsNone() {
        assertTrue(DeploymentGuard.violations(s(Set.of("prod"), true, "waf-ruleset-portal-2026-12")).isEmpty());
        assertTrue(DeploymentGuard.violations(s(Set.of("prod"), false, null)).isEmpty());
        assertTrue(DeploymentGuard.violations(s(Set.of("dev"), true, null)).isEmpty(), "dev switches the start-up checks off");
    }

    @Test void theOldSevenArgumentConstructorMeansNotExposed() {
        assertTrue(DeploymentGuard.violations(new Settings(Set.of("prod"), "oidc", JWT, MFA, 1, false, "skip")).isEmpty());
    }
}
