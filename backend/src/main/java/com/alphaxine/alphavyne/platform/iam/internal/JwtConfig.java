package com.alphaxine.alphavyne.platform.iam.internal;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Token signing and verification through Spring Security's resource-server stack (Nimbus). Local mode: HS256 with a
 * secret from the environment; OIDC mode: RS256 keys fetched from the IdP's JWKS URI (cached, rotated by Nimbus).
 */
@Configuration
public class JwtConfig {
    private static final Logger log = LoggerFactory.getLogger(JwtConfig.class);

    /**
     * HS256 key for local sessions. Outside the {@code dev} profile the key MUST be configured (JWT_SECRET, literal from the environment or a
     * secret reference); the random per-start key exists only in {@code dev} (WP-12, A-09). See {@link DeploymentGuard}.
     */
    @Bean
    public SecretKey localSigningKey(@Value("${alphavyne.auth.jwt-secret:}") String rawSecret, @Value("${spring.profiles.active:}") String profiles, SecretRefs refs) {
        return signingKey(SecretRefs.resolveConfigured(refs, "JWT_SECRET", rawSecret), DeploymentGuard.parseProfiles(profiles));
    }

    static SecretKey signingKey(String secret, java.util.Set<String> profiles) {
        byte[] key;
        if (DeploymentGuard.secretProblem("JWT_SECRET", secret) != null) {
            if (!DeploymentGuard.isDev(profiles)) {
                throw new IllegalStateException("Refusing to start: " + DeploymentGuard.secretProblem("JWT_SECRET", secret)
                        + ". A random per-start key exists only in the 'dev' profile.");
            }
            key = new byte[48];
            new SecureRandom().nextBytes(key);
            log.warn("JWT_SECRET missing or weak (dev profile): using a random key, tokens will not survive a restart and will not be valid on other replicas");
        } else {
            key = secret.getBytes(StandardCharsets.UTF_8);
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    public JwtEncoder localJwtEncoder(SecretKey localSigningKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(localSigningKey));
    }

    @Bean
    public LocalTokenService localTokenService(JwtEncoder localJwtEncoder, Clock clock,
                                               @Value("${alphavyne.auth.token-ttl-minutes:480}") int ttlMinutes) {
        return new LocalTokenService(localJwtEncoder, clock, Duration.ofMinutes(ttlMinutes));
    }

    @Bean
    public org.springframework.core.convert.converter.Converter<org.springframework.security.oauth2.jwt.Jwt,
            org.springframework.security.authentication.AbstractAuthenticationToken> principalConverter(IamService iam) {
        return new PrincipalJwtConverter(iam);
    }

    /** The one decoder Spring Security's BearerTokenAuthenticationFilter uses. */
    @Bean
    public JwtDecoder jwtDecoder(AuthSettings settings, SecretKey localSigningKey, Clock clock,
                                 @Value("${alphavyne.auth.oidc.issuer:}") String issuer,
                                 @Value("${alphavyne.auth.oidc.jwks-uri:}") String jwksUri,
                                 @Value("${alphavyne.auth.oidc.audience:}") String audience) {
        if (!settings.oidc()) {
            NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(localSigningKey).macAlgorithm(MacAlgorithm.HS256).build();
            d.setJwtValidator(IamJwtValidators.local(clock));
            return d;
        }
        if (jwksUri.isBlank()) throw new IllegalStateException("alphavyne.auth.oidc.jwks-uri is required in oidc mode");
        NimbusJwtDecoder d = NimbusJwtDecoder.withJwkSetUri(jwksUri).jwsAlgorithm(SignatureAlgorithm.RS256).build();
        d.setJwtValidator(IamJwtValidators.oidc(issuer, audience, clock));
        return d;
    }
}
