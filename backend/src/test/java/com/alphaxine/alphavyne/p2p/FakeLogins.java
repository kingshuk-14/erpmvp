package com.alphaxine.alphavyne.p2p;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.iam.api.LimitedAccounts;
import java.util.LinkedHashMap;
import java.util.Map;

/** In-memory stand-in for the IAM service's limited accounts: remembers who was created with which role and whether the login is on. */
public final class FakeLogins implements LimitedAccounts {
    public final Map<String, String> roles = new LinkedHashMap<>();
    public final Map<String, Boolean> active = new LinkedHashMap<>();

    @Override public void create(String username, String displayName, String email, String initialPassword, String role, String actor) {
        if (roles.containsKey(username)) throw new PlatformException.Conflict("Login " + username + " exists.");
        if (initialPassword == null || initialPassword.length() < 12) throw new PlatformException.Invalid("Password too short.");
        roles.put(username, role);
        active.put(username, true);
    }

    /** Logins whose initial password was replaced by the user (set by tests). */
    public final java.util.Set<String> replaced = new java.util.LinkedHashSet<>();

    @Override public boolean initialPasswordReplaced(String username) { return replaced.contains(username); }

    @Override public void setActive(String username, boolean on, String actor) {
        if (!roles.containsKey(username)) throw new PlatformException.NotFound("Login " + username);
        active.put(username, on);
    }
}
