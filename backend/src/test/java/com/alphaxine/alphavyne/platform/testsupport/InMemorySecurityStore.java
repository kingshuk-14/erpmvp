package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.iam.internal.SecurityStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class InMemorySecurityStore implements SecurityStore {
    private final Map<String, String> policy = new LinkedHashMap<>();
    private final Map<String, Mfa> mfa = new HashMap<>();
    private final Map<String, Map<String, Boolean>> codes = new HashMap<>();      // userId -> hash -> used
    private final Map<String, List<String>> history = new HashMap<>();            // oldest first
    private final Map<String, Instant> lastChange = new HashMap<>();

    @Override public synchronized Map<String, String> policy() { return new LinkedHashMap<>(policy); }
    @Override public synchronized void setPolicy(String k, String v, String actor, Instant at) { policy.put(k, v); }
    @Override public synchronized Optional<Mfa> mfa(String id) { return Optional.ofNullable(mfa.get(id)); }
    @Override public synchronized void saveMfa(Mfa m) { codes.remove(m.userId()); mfa.put(m.userId(), m); }
    @Override public synchronized boolean advanceMfaStep(String id, long step) {
        Mfa m = mfa.get(id);
        if (m == null || m.lastStep() >= step) return false;
        mfa.put(id, new Mfa(id, m.secretEnc(), m.confirmed(), step, m.enrolledAt()));
        return true;
    }
    @Override public synchronized void deleteMfa(String id) { codes.remove(id); mfa.remove(id); }
    @Override public synchronized void replaceRecoveryCodes(String id, List<String> hashes) {
        Map<String, Boolean> m = new LinkedHashMap<>();
        hashes.forEach(h -> m.put(h, false));
        codes.put(id, m);
    }
    @Override public synchronized boolean consumeRecoveryCode(String id, String hash, Instant at) {
        Map<String, Boolean> m = codes.get(id);
        if (m == null || !Boolean.FALSE.equals(m.get(hash))) return false;
        m.put(hash, true);
        return true;
    }
    @Override public synchronized int recoveryCodesLeft(String id) { return (int) codes.getOrDefault(id, Map.of()).values().stream().filter(u -> !u).count(); }
    @Override public synchronized List<String> passwordHistory(String id, int limit) {
        List<String> h = new ArrayList<>(history.getOrDefault(id, List.of()));
        java.util.Collections.reverse(h);
        return h.subList(0, Math.min(limit, h.size()));
    }
    @Override public synchronized void addPasswordHistory(String id, String hash, Instant at) { history.computeIfAbsent(id, k -> new ArrayList<>()).add(hash); lastChange.put(id, at); }
    private final java.util.Set<String> mustChange = new java.util.HashSet<>();
    @Override public synchronized boolean passwordMustChange(String id) { return mustChange.contains(id); }
    @Override public synchronized void setPasswordMustChange(String id, boolean v) { if (v) mustChange.add(id); else mustChange.remove(id); }
    @Override public synchronized Optional<Instant> lastPasswordChange(String id) { return Optional.ofNullable(lastChange.get(id)); }
}
