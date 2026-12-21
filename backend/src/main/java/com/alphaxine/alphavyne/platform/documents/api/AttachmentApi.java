package com.alphaxine.alphavyne.platform.documents.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;

/** Files on an object of another module (PLATFORM-096, HCM-016/056). The caller module has already checked its own permission and scope; the {@link AttachmentGuard} of the type is checked again. */
public interface AttachmentApi {
    /** Adds a file; a file with the same name on the same object becomes a new version of it. */
    Map<String, Object> attach(String refType, String refId, String filename, String contentType, byte[] data, String note, Principal by);

    List<Map<String, Object>> list(String refType, String refId, Principal by);

    /** {filename, contentType, base64, version, sha256}; version null = latest. */
    Map<String, Object> download(String refType, String refId, String number, Integer version, Principal by);

    void remove(String refType, String refId, String number, Principal by);

    /** Number of live files on the object (no access check: for counts shown to a caller who already may see the object). */
    long count(String refType, String refId);
}
