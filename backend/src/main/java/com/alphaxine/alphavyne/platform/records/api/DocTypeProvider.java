package com.alphaxine.alphavyne.platform.records.api;

import java.util.List;

/** A module registers the document types it owns by exposing one bean of this type. */
public interface DocTypeProvider {
    List<DocType> docTypes();

    /** Reference (configuration) kinds of the module, maintained in the Admin Console; default none. */
    default List<RefKind> refKinds() { return List.of(); }

    /** One demo configuration record (loaded only when demo data is on, and only into an empty kind). */
    record RefSeed(String kind, String code, java.util.Map<String, Object> fields) {}

    /** Example configuration records for demo installations; default none. Labelled demo: they are examples, not advice. */
    default List<RefSeed> demoReferenceData() { return List.of(); }
}
