package com.alphaxine.alphavyne.platform.common.deploy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard.Settings;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-12: every start-up refusal rule, without Spring. What only a real boot can prove is listed in docs/STATUS.md (wave 8). */
class DeploymentGuardTest {
    static final String JWT = "J7f3kQ9xLm2Vb8Zt4Ry6Wc1Nd5Hp0GsA";
    static final String MFA = "M2q8Ve4Tn7Xb1Kc9Dz3Fy6Lp0Rw5Hs8U";

    static Settings ok() { return new Settings(Set.of("json-logs"), "oidc", JWT, MFA, 1, false, "skip"); }
    static Settings with(Set<String> profiles, String auth, String jwt, String mfa, int replicas, boolean inet, String mig) { return new Settings(profiles, auth, jwt, mfa, replicas, inet, mig); }

    @Test void aCompleteProductionConfigurationHasNoViolations() {
        assertTrue(DeploymentGuard.violations(ok()).isEmpty());
        assertTrue(DeploymentGuard.violations(with(Set.of(), "local", JWT, MFA, 1, false, "only")).isEmpty(), "single replica, local auth, migration job: allowed");
        DeploymentGuard.enforce(ok());
    }

    @Test void missingJwtSecretIsRefusedInProdAndWhenNoProfileIsSet() {
        for (Set<String> profiles : List.of(Set.of("prod"), Set.<String>of(), Set.of("json-logs"), Set.of("staging"))) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> DeploymentGuard.enforce(with(profiles, "local", "", MFA, 1, false, "skip")));
            assertTrue(e.getMessage().contains("JWT_SECRET is not set"), e.getMessage());
            assertTrue(e.getMessage().contains("'dev' profile"));
        }
    }

    @Test void missingMfaKeyIsRefusedAndNeverDerivedFromTheJwtSecretOutsideDev() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> DeploymentGuard.enforce(with(Set.of("prod"), "local", JWT, "", 1, false, "skip")));
        assertTrue(e.getMessage().contains("MFA_ENCRYPTION_KEY is not set"), e.getMessage());
    }

    @Test void shortRepetitiveAndSharedSecretsAreRefused() {
        assertTrue(String.join(" ", DeploymentGuard.violations(with(Set.of(), "oidc", "short", MFA, 1, false, "skip"))).contains("shorter than 32"));
        assertTrue(String.join(" ", DeploymentGuard.violations(with(Set.of(), "oidc", "a".repeat(40), MFA, 1, false, "skip"))).contains("too repetitive"));
        assertTrue(String.join(" ", DeploymentGuard.violations(with(Set.of(), "oidc", JWT, JWT, 1, false, "skip"))).contains("must differ"));
    }

    @Test void messagesNeverContainTheSecretValues() {
        String all = String.join(" ", DeploymentGuard.violations(with(Set.of(), "local", "hunter2hunter2", JWT, 3, true, "on-start")));
        assertFalse(all.contains("hunter2"));
        assertFalse(all.contains(JWT));
    }

    @Test void localAuthWithMoreThanOneReplicaIsRefused() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> DeploymentGuard.enforce(with(Set.of("prod"), "local", JWT, MFA, 2, false, "skip")));
        assertTrue(e.getMessage().contains("single replica"), e.getMessage());
        DeploymentGuard.enforce(with(Set.of("prod"), "oidc", JWT, MFA, 6, false, "skip"));   // OIDC may scale
        assertEquals(1, DeploymentGuard.violations(with(Set.of(), "local", JWT, MFA, 0, false, "skip")).size(), "zero replicas is a configuration error");
    }

    @Test void localAuthOnAnInternetFacingDeploymentIsRefused() {
        assertTrue(String.join(" ", DeploymentGuard.violations(with(Set.of(), "local", JWT, MFA, 1, true, "skip"))).contains("internet-facing"));
        assertTrue(DeploymentGuard.violations(with(Set.of(), "oidc", JWT, MFA, 1, true, "skip")).isEmpty());
    }

    @Test void migrationsInTheApplicationProcessAreRefusedOutsideDev() {
        assertTrue(String.join(" ", DeploymentGuard.violations(with(Set.of(), "oidc", JWT, MFA, 1, false, "on-start"))).contains("MIGRATIONS_MODE=on-start"));
        assertEquals(1, DeploymentGuard.violations(with(Set.of(), "oidc", JWT, MFA, 1, false, "")).size(), "the default is on-start");
        assertTrue(DeploymentGuard.violations(with(Set.of(), "oidc", JWT, MFA, 1, false, "only")).isEmpty());
    }

    @Test void theDevProfileSwitchesEveryRuleOffAndNothingElseDoes() {
        assertTrue(DeploymentGuard.violations(with(Set.of("dev"), "local", "", "", 5, true, "on-start")).isEmpty());
        assertTrue(DeploymentGuard.violations(with(DeploymentGuard.parseProfiles(" Dev , json-logs"), "local", "", "", 5, true, "on-start")).isEmpty(), "profile names are trimmed and case-insensitive");
        assertFalse(DeploymentGuard.isDev(Set.of("development")));
        assertFalse(DeploymentGuard.isDev(Set.of()));
        assertFalse(DeploymentGuard.isDev(null));
    }

    @Test void everyProblemIsReportedInOnePass() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> DeploymentGuard.enforce(with(Set.of(), "local", "", "", 3, true, "on-start")));
        assertTrue(e.getMessage().contains("5 problems"), e.getMessage());
    }

    @Test void databaseRoleRuleAppliesOnlyToTheProcessThatDoesNotMigrate() {
        List<String> reasons = List.of("owns table fi.journal");
        assertNotNull(DeploymentGuard.ddlViolation(Set.of("prod"), "skip", reasons));
        assertTrue(DeploymentGuard.ddlViolation(Set.of("prod"), "skip", reasons).contains("separate DML-only user"));
        assertNull(DeploymentGuard.ddlViolation(Set.of("prod"), "skip", List.of()), "a DML-only role passes");
        assertNull(DeploymentGuard.ddlViolation(Set.of("prod"), "only", reasons), "the migration job needs DDL");
        assertNull(DeploymentGuard.ddlViolation(Set.of("dev"), "skip", reasons));
    }
}
