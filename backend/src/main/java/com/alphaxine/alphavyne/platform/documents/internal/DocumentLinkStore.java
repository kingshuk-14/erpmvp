package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.util.List;

public interface DocumentLinkStore {
    /** Returns false if the identical link already existed. */
    boolean insert(DocumentLinks.Link link, java.time.Instant at);

    /** Links where the document is the source or the target. */
    List<DocumentLinks.Link> touching(DocumentRef ref);
}
