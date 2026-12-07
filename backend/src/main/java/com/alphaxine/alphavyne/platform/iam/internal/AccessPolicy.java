package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.lang.reflect.Method;

/**
 * The single decision point for endpoint access. Fails closed: a handler method with no declaration, or with
 * more than one, is denied (the permission-lint test also fails the build for it).
 */
public final class AccessPolicy {
    private AccessPolicy() {}

    public enum Kind { PUBLIC, AUTHENTICATED, PERMISSION, UNDECLARED }

    public record Requirement(Kind kind, String permission) {}

    public static Requirement requirementOf(Method m) {
        RequirePermission p = m.getAnnotation(RequirePermission.class);
        boolean auth = m.isAnnotationPresent(RequireAuthenticated.class);
        boolean pub = m.isAnnotationPresent(PublicEndpoint.class);
        int declared = (p != null ? 1 : 0) + (auth ? 1 : 0) + (pub ? 1 : 0);
        if (declared != 1) return new Requirement(Kind.UNDECLARED, null);
        if (pub) return new Requirement(Kind.PUBLIC, null);
        if (auth) return new Requirement(Kind.AUTHENTICATED, null);
        return new Requirement(Kind.PERMISSION, p.value());
    }

    /** Throws 403 unless the principal satisfies the requirement. {@code who} must be non-null for non-public. */
    public static void enforce(Requirement r, Principal who) {
        switch (r.kind()) {
            case PUBLIC -> { }
            case AUTHENTICATED -> { if (who == null) throw new PlatformException.Unauthorized("Authentication required."); }
            case PERMISSION -> {
                if (who == null) throw new PlatformException.Unauthorized("Authentication required.");
                if (!who.has(r.permission())) throw new PlatformException.Forbidden("You do not have permission " + r.permission() + ".");
            }
            case UNDECLARED -> throw new PlatformException.Forbidden("Endpoint has no access declaration.");
        }
    }
}
