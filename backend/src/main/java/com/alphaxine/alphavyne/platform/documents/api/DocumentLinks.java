package com.alphaxine.alphavyne.platform.documents.api;

import java.util.List;

/**
 * The document-flow graph. Modules record how documents follow each other; screens show the flow.
 * {@link #link} joins the caller's transaction: the link exists exactly when the documents it connects were committed.
 */
public interface DocumentLinks {
    enum Kind { FOLLOW_ON, REVERSAL, CLEARING, REFERENCE }

    record Link(DocumentRef source, DocumentRef target, Kind kind, String companyCode, String createdBy) {}

    /** Idempotent: linking the same pair with the same kind twice is a no-op. */
    void link(DocumentRef source, DocumentRef target, Kind kind, String companyCode, String actor);

    /** Every link reachable from {@code start} in either direction (the whole connected flow), at most {@code maxLinks}. */
    List<Link> flow(DocumentRef start, int maxLinks);
}
