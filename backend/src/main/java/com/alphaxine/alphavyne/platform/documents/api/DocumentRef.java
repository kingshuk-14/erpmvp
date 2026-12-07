package com.alphaxine.alphavyne.platform.documents.api;

/** A document in some module, identified by a type code owned by that module (e.g. FI_DOC, MM_PO) and its id. */
public record DocumentRef(String type, String id) {
    @Override public String toString() { return type + ":" + id; }
}
