package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.documents.api.AttachmentGuard;
import com.alphaxine.alphavyne.platform.security.Principal;
import org.springframework.stereotype.Component;

/** Keeps the guard list non-empty and refuses everything: a reference type with no owner module rule has no files (fail closed). */
@Component
public class NoAttachmentGuard implements AttachmentGuard {
    @Override public String refType() { return "none.none"; }
    @Override public boolean canRead(String refId, Principal caller) { return false; }
    @Override public boolean canWrite(String refId, Principal caller) { return false; }
}
