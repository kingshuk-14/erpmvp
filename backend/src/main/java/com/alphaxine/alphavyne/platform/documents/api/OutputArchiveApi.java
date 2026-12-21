package com.alphaxine.alphavyne.platform.documents.api;

import java.util.List;
import java.util.Optional;

/**
 * PLATFORM-057: archive of issued output (the PDF a customer or employee actually received). An archived item is never changed or removed: a corrected document is archived as a new version.
 * Modules call {@link #archive} when they issue a document and serve {@link #content} afterwards, so a later change of layout or template does not alter what was issued.
 */
public interface OutputArchiveApi {
    record Item(String number, String outputType, String ref, long version, String sha256, long size, String filename, String contentType, String archivedBy, String archivedAt) {}

    /** True when documents.archive.enabled is on. Callers check it and carry on without archiving when off. */
    boolean enabled();

    /** Stores the bytes as the next version of (outputType, ref); the same bytes as the latest version are not stored twice. Throws if the archive is switched off. */
    Item archive(String outputType, String ref, String filename, String contentType, byte[] data, String by);

    Optional<Item> latest(String outputType, String ref);

    List<Item> list(String outputType, String ref);

    /** The archived bytes, re-hashed against the recorded SHA-256; throws if they no longer match. */
    byte[] content(String number);
}
