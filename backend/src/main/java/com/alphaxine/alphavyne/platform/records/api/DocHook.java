package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;

/**
 * Business rules of one document type, called by the {@link DocEngine} inside the document's transaction. A hook may call other modules'
 * {@code api}s (PostingApi, document links...) and must throw {@code PlatformException.Invalid} to veto; the whole transaction then rolls back.
 */
public interface DocHook {
    String module();

    String kind();

    /** True if this hook serves the given document kind (a module may route all its kinds through one hook by returning true for several kinds). */
    default boolean handles(String k) { return kind().equals(k); }

    /** After field validation, before the document is saved (create or draft edit). May return a changed copy. */
    default Doc beforeSave(Doc d, Principal by, boolean creating) { return d; }

    /** Runs the action's business effect (stock move, posting...) and returns the document to store; the engine then sets the target status. */
    default Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return d; }

    /**
     * True to send this action through the generic approval chains even though the document type did not declare it as an approval step (a module flag decides, e.g. HCM-003).
     * With no chain configured for the document type the action then runs at once, exactly as a declared approval step does.
     */
    default boolean routeThroughApproval(Doc d, String action, Principal by) { return false; }

    /**
     * Row-level read access beyond permission and org scope (for example project team membership, PS-053). Called for every document the engine reads, lists, edits or runs an action on;
     * false hides the document (a read is answered as not found, a list leaves it out). All hooks that serve the kind are asked; default: visible.
     */
    default boolean visible(Doc d, Principal by) { return true; }
}
