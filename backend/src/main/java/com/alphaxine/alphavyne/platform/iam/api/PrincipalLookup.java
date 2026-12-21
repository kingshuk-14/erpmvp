package com.alphaxine.alphavyne.platform.iam.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Optional;

/** Looks up another person's permissions and scopes, for a module that must decide "could this person do it" (approval delegation). Active logins only: unknown or switched-off gives empty (fail closed). */
public interface PrincipalLookup {
    Optional<Principal> activePrincipal(String username);
}
