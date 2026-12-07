package com.alphaxine.alphavyne.platform.iam.internal;

import java.time.Duration;
import java.util.List;

/**
 * Authentication settings, bound from alphavyne.auth.* (12-factor: environment variables). passwordMinLength, maxFailedAttempts and
 * lockDuration are only the DEFAULTS of the security policy; an administrator's saved policy overrides them (SecurityPolicyService).
 */
public record AuthSettings(String mode, int passwordMinLength, int maxFailedAttempts, Duration lockDuration,
                           boolean autoProvisionOidcUsers, String oidcUsernameClaim,
                           List<String> oidcMfaAmrValues, List<String> oidcMfaAcrValues, String mfaIssuer) {
    public static final List<String> DEFAULT_MFA_AMR = List.of("mfa", "otp", "hwk", "swk", "fpt", "face", "retina", "pop");

    public AuthSettings(String mode, int passwordMinLength, int maxFailedAttempts, Duration lockDuration,
                        boolean autoProvisionOidcUsers, String oidcUsernameClaim) {
        this(mode, passwordMinLength, maxFailedAttempts, lockDuration, autoProvisionOidcUsers, oidcUsernameClaim,
                DEFAULT_MFA_AMR, List.of(), "AlphaVyne");
    }

    public boolean oidc() { return "oidc".equalsIgnoreCase(mode); }
}
