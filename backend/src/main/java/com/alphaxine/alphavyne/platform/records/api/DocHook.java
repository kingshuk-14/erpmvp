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
}
