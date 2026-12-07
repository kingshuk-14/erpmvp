package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class InMemoryDocumentLinkStore implements DocumentLinkStore {
    private final Set<String> keys = new LinkedHashSet<>();
    private final List<DocumentLinks.Link> links = new ArrayList<>();

    @Override public synchronized boolean insert(DocumentLinks.Link l, Instant at) {
        if (!keys.add(l.source() + ">" + l.target() + ">" + l.kind())) return false;
        links.add(l);
        return true;
    }

    @Override public synchronized List<DocumentLinks.Link> touching(DocumentRef r) {
        return links.stream().filter(l -> l.source().equals(r) || l.target().equals(r)).toList();
    }

    public synchronized List<DocumentLinks.Link> all() { return new ArrayList<>(links); }
}
