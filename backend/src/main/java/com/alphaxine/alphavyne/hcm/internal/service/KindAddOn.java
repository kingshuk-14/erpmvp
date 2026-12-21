package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import java.util.Set;

/**
 * Rules a gap-wave service adds to a kind that another service owns (for example the employee). The {@link HcmHooks.Router} calls the owner first, then every add-on of the kind, then the HR rules.
 * {@link #takeAction} lets an add-on handle an action instead of the owner (it returns null when it does not).
 */
public interface KindAddOn {
    Set<String> addOnKinds();

    default Doc afterSave(Doc d, Principal by, boolean creating) { return d; }

    /** Returns the document to store when this add-on handles the action itself, or null to leave the action to the owner. */
    default Doc takeAction(Doc d, String action, Map<String, Object> params, Principal by) { return null; }

    default Doc afterAction(Doc d, String action, Map<String, Object> params, Principal by) { return d; }
}
