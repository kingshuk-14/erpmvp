package com.alphaxine.alphavyne.platform.iam.internal;

/** Called inside the transaction of a role or user change; throws a 422 to veto the change when segregation-of-duties enforcement is on. */
public interface SodGuard {
    void afterUserChange(String userId, String username);

    void afterRoleChange(String roleCode);
}
