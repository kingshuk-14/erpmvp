package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class IamConfig {
    @Bean
    public AuthSettings authSettings(@Value("${alphavyne.auth.mode:local}") String mode,
                                     @Value("${alphavyne.auth.password-min-length:12}") int minLen,
                                     @Value("${alphavyne.auth.max-failed-attempts:5}") int maxFailed,
                                     @Value("${alphavyne.auth.lock-minutes:15}") int lockMinutes,
                                     @Value("${alphavyne.auth.oidc.auto-provision:true}") boolean autoProvision,
                                     @Value("${alphavyne.auth.oidc.username-claim:preferred_username}") String claim,
                                     @Value("${alphavyne.auth.oidc.mfa-amr-values:mfa,otp,hwk,swk,fpt,face,retina,pop}") String amr,
                                     @Value("${alphavyne.auth.oidc.mfa-acr-values:}") String acr,
                                     @Value("${alphavyne.auth.mfa.issuer:AlphaVyne}") String mfaIssuer) {
        if (!mode.equalsIgnoreCase("local") && !mode.equalsIgnoreCase("oidc")) {
            throw new IllegalStateException("alphavyne.auth.mode must be 'local' or 'oidc'");
        }
        return new AuthSettings(mode.toLowerCase(), minLen, maxFailed, Duration.ofMinutes(lockMinutes), autoProvision, claim,
                split(amr), split(acr), mfaIssuer);
    }

    /**
     * Encrypts TOTP seeds at rest. Key material: MFA_ENCRYPTION_KEY (literal or secret reference). Outside the {@code dev} profile it is mandatory:
     * the derived-from-JWT_SECRET and random-per-start fallbacks exist only in {@code dev} (WP-12, A-09).
     */
    @Bean
    public SecretCipher secretCipher(@Value("${alphavyne.auth.mfa.encryption-key:}") String rawKey, @Value("${alphavyne.auth.jwt-secret:}") String rawJwtSecret,
                                     @Value("${spring.profiles.active:}") String profiles, SecretRefs refs) {
        return secretCipher(SecretRefs.resolveConfigured(refs, "MFA_ENCRYPTION_KEY", rawKey), SecretRefs.resolveConfigured(refs, "JWT_SECRET", rawJwtSecret),
                DeploymentGuard.parseProfiles(profiles));
    }

    static SecretCipher secretCipher(String key, String jwtSecret, java.util.Set<String> profiles) {
        org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(IamConfig.class);
        if (DeploymentGuard.secretProblem("MFA_ENCRYPTION_KEY", key) == null) return new SecretCipher(key);
        if (!DeploymentGuard.isDev(profiles)) {
            throw new IllegalStateException("Refusing to start: " + DeploymentGuard.secretProblem("MFA_ENCRYPTION_KEY", key)
                    + ". Deriving it from JWT_SECRET or using a random key exists only in the 'dev' profile.");
        }
        if (jwtSecret != null && jwtSecret.length() >= 32) {
            log.warn("MFA_ENCRYPTION_KEY not set (dev profile): the MFA seed encryption key is derived from JWT_SECRET.");
            return new SecretCipher("mfa-seed-key:" + jwtSecret);
        }
        byte[] r = new byte[48];
        new java.security.SecureRandom().nextBytes(r);
        log.warn("Neither MFA_ENCRYPTION_KEY nor JWT_SECRET is set (dev profile): MFA seeds are encrypted with a random key and become unreadable after a restart.");
        return new SecretCipher(java.util.Base64.getEncoder().encodeToString(r));
    }

    @Bean
    public PasswordHasher passwordHasher(@Value("${alphavyne.auth.pbkdf2-iterations:210000}") int iterations) {
        return new PasswordHasher(iterations);
    }

    private static java.util.List<String> split(String csv) {
        return java.util.Arrays.stream(csv.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }
}
