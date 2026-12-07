package com.alphaxine.alphavyne.platform.iam.api;

/**
 * Creates and switches off logins for external parties (supplier portal, later customer portal) on behalf of a module. The account gets exactly one role, no
 * organisation scope, and the usual password policy applies. Joins the caller's transaction.
 */
public interface LimitedAccounts {
    /** Creates a local login with the given (limited) role. Validation problems surface as {@code PlatformException.Invalid}; an existing name as {@code Conflict}. */
    void create(String username, String displayName, String email, String initialPassword, String role, String actor);

    /** Switches the login on or off (a switched-off login cannot sign in). Unknown login: {@code NotFound}. */
    void setActive(String username, boolean active, String actor);
}
