package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.iam.api.IamAccessPermissions;

/** Package-private alias so that the service reads the permission codes from one place. */
final class IamAccessPermissionsRef {
    static final String READ = IamAccessPermissions.RECERT_READ;

    private IamAccessPermissionsRef() {}
}
