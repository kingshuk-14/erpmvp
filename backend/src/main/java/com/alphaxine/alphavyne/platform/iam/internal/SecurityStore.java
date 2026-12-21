package com.alphaxine.alphavyne.platform.iam.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Persistence for the security policy, MFA enrolment, recovery codes and password history. */
public interface SecurityStore {
    record Mfa(String userId, String secretEnc, boolean confirmed, long lastStep, Instant enrolledAt) {}

    Map<String, String> policy();

    void setPolicy(String key, String value, String actor, Instant at);

    Optional<Mfa> mfa(String userId);

    /** Insert or replace the enrolment of the user (replacing also drops all recovery codes). */
    void saveMfa(Mfa m);

    /** Marks a time step as used; false if a step >= it was already used (concurrent replay). */
    boolean advanceMfaStep(String userId, long step);

    void deleteMfa(String userId);

    void replaceRecoveryCodes(String userId, List<String> hashes);

    /** Burns one unused code; false if it does not exist or was used. */
    boolean consumeRecoveryCode(String userId, String hash, Instant at);

    int recoveryCodesLeft(String userId);

    /** Newest first. */
    List<String> passwordHistory(String userId, int limit);

    void addPasswordHistory(String userId, String hash, Instant at);

    /** A-820: true while the user must replace the password before anything else works (set by an administrator reset or the creation of a handed-over login). */
    boolean passwordMustChange(String userId);

    void setPasswordMustChange(String userId, boolean value);

    /** When the current password was set (the newest history entry); empty for accounts that predate the history table. */
    Optional<Instant> lastPasswordChange(String userId);
}
