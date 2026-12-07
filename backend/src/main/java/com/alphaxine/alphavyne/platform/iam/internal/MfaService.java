package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * TOTP enrolment and verification for local users (RFC 6238), recovery codes and lockout. Every step before a session exists is driven by the
 * short-lived challenge token from {@link IamService#login}. A wrong code counts toward the same lockout as a wrong password.
 */
@Service
public class MfaService {
    static final int RECOVERY_CODES = 10;
    static final int WINDOW_STEPS = 1;                       // +-30 s clock drift
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // no 0/O/1/I
    private static final SecureRandom RANDOM = new SecureRandom();

    public record Enrolment(String secret, String otpauthUri) {}
    public record Confirmed(List<String> recoveryCodes, IamService.LoginResult login) {}
    public record Status(boolean enrolled, boolean required, int recoveryCodesLeft) {}

    private final IamService iam;
    private final IamStore store;
    private final SecurityStore sec;
    private final SecretCipher cipher;
    private final JwtDecoder decoder;
    private final AuditLog audit;
    private final Clock clock;
    private final SecurityPolicyService policy;
    private final AuthSettings settings;
    private final MfaGate gate;

    public MfaService(IamService iam, IamStore store, SecurityStore sec, SecretCipher cipher, JwtDecoder decoder, AuditLog audit,
                      Clock clock, SecurityPolicyService policy, AuthSettings settings, MfaGate gate) {
        this.iam = iam; this.store = store; this.sec = sec; this.cipher = cipher; this.decoder = decoder; this.audit = audit;
        this.clock = clock; this.policy = policy; this.settings = settings; this.gate = gate;
    }

    private static PlatformException.Unauthorized bad() { return new PlatformException.Unauthorized("Invalid or expired sign-in. Start again."); }

    /** The user behind a valid challenge token; anything else is a 401. */
    private IamStore.User challengeUser(String mfaToken) {
        if (settings.oidc()) throw new PlatformException.NotFound("Local MFA is not used; the identity provider handles it.");
        if (mfaToken == null) throw bad();
        try {
            Map<String, Object> c = decoder.decode(mfaToken).getClaims();
            if (!Boolean.TRUE.equals(c.get(IamService.MFA_PENDING))) throw bad();
            IamStore.User u = store.user(String.valueOf(c.get("sub"))).orElseThrow(MfaService::bad);
            Instant now = clock.instant();
            if (!u.active() || (u.lockedUntil() != null && u.lockedUntil().isAfter(now))) throw bad();
            return u;
        } catch (JwtException e) {
            throw bad();
        }
    }

    @Transactional
    public Enrolment enrol(String mfaToken) {
        IamStore.User u = challengeUser(mfaToken);
        if (sec.mfa(u.id()).map(SecurityStore.Mfa::confirmed).orElse(false)) throw new PlatformException.Conflict("MFA is already set up for this account.");
        byte[] secret = Totp.newSecret();
        sec.saveMfa(new SecurityStore.Mfa(u.id(), cipher.encrypt(secret), false, 0, clock.instant()));
        audit.record(AuditEvent.of(u.username(), "iam", "MFA_ENROLMENT_STARTED", "user", u.id()));
        return new Enrolment(Totp.base32(secret), Totp.uri(settings.mfaIssuer(), u.username(), secret));
    }

    @Transactional
    public Confirmed confirmEnrol(String mfaToken, String code) {
        IamStore.User u = challengeUser(mfaToken);
        SecurityStore.Mfa m = sec.mfa(u.id()).filter(x -> !x.confirmed()).orElseThrow(() -> new PlatformException.Conflict("Start enrolment first."));
        long step = Totp.verify(cipher.decrypt(m.secretEnc()), code, clock.instant().getEpochSecond(), WINDOW_STEPS, 0);
        if (step < 0) { failed(u, "enrolment code"); throw new PlatformException.Unauthorized("That code is not correct."); }
        sec.saveMfa(new SecurityStore.Mfa(u.id(), m.secretEnc(), true, step, m.enrolledAt()));
        List<String> codes = newRecoveryCodes(u.id());
        audit.record(AuditEvent.of(u.username(), "iam", "MFA_ENROLLED", "user", u.id()));
        return new Confirmed(codes, iam.completeLogin(u, List.of("pwd", "otp")));
    }

    @Transactional
    public IamService.LoginResult verify(String mfaToken, String code, String recoveryCode) {
        IamStore.User u = challengeUser(mfaToken);
        SecurityStore.Mfa m = sec.mfa(u.id()).filter(SecurityStore.Mfa::confirmed).orElseThrow(MfaService::bad);
        if (recoveryCode != null && !recoveryCode.isBlank()) {
            if (!sec.consumeRecoveryCode(u.id(), hashCode(recoveryCode), clock.instant())) { failed(u, "recovery code"); throw new PlatformException.Unauthorized("That recovery code is not valid."); }
            audit.record(AuditEvent.of(u.username(), "iam", "MFA_RECOVERY_CODE_USED", "user", u.id()).withDetail(sec.recoveryCodesLeft(u.id()) + " left"));
            return iam.completeLogin(u, List.of("pwd", "rcv"));
        }
        long step = Totp.verify(cipher.decrypt(m.secretEnc()), code, clock.instant().getEpochSecond(), WINDOW_STEPS, m.lastStep());
        if (step < 0 || !sec.advanceMfaStep(u.id(), step)) { failed(u, "code"); throw new PlatformException.Unauthorized("That code is not correct."); }
        return iam.completeLogin(u, List.of("pwd", "otp"));
    }

    public Status status(String userId, java.util.Set<String> permissions) {
        IamStore.User u = store.user(userId).orElseThrow(() -> new PlatformException.NotFound("User not found."));
        boolean enrolled = sec.mfa(userId).map(SecurityStore.Mfa::confirmed).orElse(false);
        return new Status(enrolled, gate.required(u, permissions), enrolled ? sec.recoveryCodesLeft(userId) : 0);
    }

    /** Needs a valid current TOTP code; replaces all recovery codes. */
    @Transactional
    public List<String> regenerateRecoveryCodes(String userId, String code) {
        IamStore.User u = store.user(userId).orElseThrow(() -> new PlatformException.NotFound("User not found."));
        SecurityStore.Mfa m = sec.mfa(userId).filter(SecurityStore.Mfa::confirmed).orElseThrow(() -> new PlatformException.Conflict("MFA is not set up."));
        long step = Totp.verify(cipher.decrypt(m.secretEnc()), code, clock.instant().getEpochSecond(), WINDOW_STEPS, m.lastStep());
        if (step < 0 || !sec.advanceMfaStep(userId, step)) { failed(u, "code (recovery code regeneration)"); throw new PlatformException.Invalid("That code is not correct."); }
        audit.record(AuditEvent.of(u.username(), "iam", "MFA_RECOVERY_CODES_REGENERATED", "user", userId));
        return newRecoveryCodes(userId);
    }

    /** Administrator removes a user's second factor (lost device); the user must enrol again at the next sign-in. */
    @Transactional
    public void reset(String userId, String actor) {
        IamStore.User u = store.user(userId).orElseThrow(() -> new PlatformException.NotFound("User not found."));
        sec.deleteMfa(userId);
        audit.record(AuditEvent.of(actor, "iam", "MFA_RESET", "user", userId).withDetail("for " + u.username()));
    }

    private void failed(IamStore.User u, String what) {
        Instant now = clock.instant();
        store.recordLoginFailure(u.id(), policy.maxFailedAttempts(), now.plus(policy.lockDuration()));
        audit.record(AuditEvent.of(u.username(), "iam", "MFA_FAILED", "user", u.id()).withDetail("wrong " + what));
    }

    private List<String> newRecoveryCodes(String userId) {
        List<String> plain = new ArrayList<>(), hashes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < 10; j++) sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
            String c = sb.substring(0, 5) + "-" + sb.substring(5);
            plain.add(c);
            hashes.add(hashCode(c));
        }
        sec.replaceRecoveryCodes(userId, hashes);
        return plain;
    }

    static String hashCode(String code) {
        try {
            String norm = code.replace("-", "").replace(" ", "").trim().toUpperCase();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(norm.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
