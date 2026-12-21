package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.security.Principal;

/** Told by the document engine every time a document (or a list of documents) of a kind is read by a person. The privacy module implements it (read-access log, PLATFORM-043); it must never throw. */
public interface ReadAccessSink {
    /** @param number the document read, or null for a list; @param rows how many documents a list returned (1 for a single read) */
    void read(String module, String kind, String number, String companyCode, int rows, Principal by);
}
