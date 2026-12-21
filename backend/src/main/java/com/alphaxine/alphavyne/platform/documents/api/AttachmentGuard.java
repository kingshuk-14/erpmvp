package com.alphaxine.alphavyne.platform.documents.api;

import com.alphaxine.alphavyne.platform.security.Principal;

/**
 * The owner of a kind of object that files may be attached to (for example an HR employee record) decides who may see and add files. The generic attachment endpoints
 * refuse every reference type that has no guard (fail closed): the documents module never decides on behalf of another module.
 */
public interface AttachmentGuard {
    /** The reference type this guard answers for, e.g. "hcm.employee". */
    String refType();

    /** May the caller see the files attached to this object (and does the object exist)? */
    boolean canRead(String refId, Principal caller);

    /** May the caller add, replace or remove files on this object? */
    boolean canWrite(String refId, Principal caller);
}
