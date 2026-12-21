package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/** Wave W4 Sourcing: supplier change requests raised by the supplier in the portal (SRC-023). The supplier can only ask; the buyer verifies and approves. */
public final class SrcW4 {
    private SrcW4() {}

    public static final String P_PORTAL_CHANGE = "src.portal.supplier_change";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_PORTAL_CHANGE, "Portal: ask for a change of the supplier's own profile, contact, bank or tax data")); }
}
