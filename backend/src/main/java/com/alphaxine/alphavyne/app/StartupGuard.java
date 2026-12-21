package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Refuses to start an unsafe deployment (WP-12). The check runs in the constructor, i.e. while Spring creates singletons, so a failure
 * aborts the application context before the server accepts a request. All rules are in {@link DeploymentGuard} (unit-tested without Spring);
 * this class only reads the environment. Active profiles are read from {@code spring.profiles.active} (SPRING_PROFILES_ACTIVE or a system
 * property); profiles set programmatically are not seen, which can only make the guard stricter, never looser.
 */
@Component
public class StartupGuard {
    private static final Logger log = LoggerFactory.getLogger(StartupGuard.class);

    public StartupGuard(@Value("${spring.profiles.active:}") String profiles,
                        @Value("${alphavyne.auth.mode:local}") String authMode,
                        @Value("${alphavyne.auth.jwt-secret:}") String jwtSecret,
                        @Value("${alphavyne.auth.mfa.encryption-key:}") String mfaKey,
                        @Value("${alphavyne.deploy.replicas:1}") int replicas,
                        @Value("${alphavyne.deploy.internet-facing:false}") boolean internetFacing,
                        @Value("${alphavyne.migrations.mode:on-start}") String migrationsMode,
                        @Value("${portal.public_exposure:false}") boolean portalPublicExposure,
                        @Value("${portal.waf-marker:}") String wafMarker,
                        SecretRefs refs) {
        DeploymentGuard.Settings s = new DeploymentGuard.Settings(DeploymentGuard.parseProfiles(profiles), authMode,
                SecretRefs.resolveConfigured(refs, "JWT_SECRET", jwtSecret), SecretRefs.resolveConfigured(refs, "MFA_ENCRYPTION_KEY", mfaKey),
                replicas, internetFacing, migrationsMode, portalPublicExposure, wafMarker);
        DeploymentGuard.enforce(s);
        if (DeploymentGuard.isDev(s.profiles())) log.warn("Profile 'dev' is active: the start-up safety checks (secrets, single-replica local auth, separate migration user) are OFF. Never use it for real data.");
    }
}
