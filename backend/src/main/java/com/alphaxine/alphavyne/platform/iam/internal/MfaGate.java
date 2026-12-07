package com.alphaxine.alphavyne.platform.iam.internal;

import java.util.Set;

/** Decides whether a user must use multi-factor authentication. The product implementation is {@link PolicyMfaGate}. */
public interface MfaGate {
    boolean required(IamStore.User user, Set<String> permissions);
}
