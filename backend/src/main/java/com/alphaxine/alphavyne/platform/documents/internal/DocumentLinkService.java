package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentLinkService implements DocumentLinks {
    static final Pattern TYPE = Pattern.compile("[A-Z][A-Z0-9_]{1,31}");

    private final DocumentLinkStore store;
    private final Clock clock;

    public DocumentLinkService(DocumentLinkStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void link(DocumentRef source, DocumentRef target, Kind kind, String companyCode, String actor) {
        check(source, "source");
        check(target, "target");
        if (kind == null) throw new PlatformException.Invalid("Link kind is required.");
        if (source.equals(target)) throw new PlatformException.Invalid("A document cannot be linked to itself.");
        store.insert(new Link(source, target, kind, companyCode, actor == null ? "system" : actor),
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS));
    }

    private static void check(DocumentRef r, String what) {
        if (r == null || r.type() == null || !TYPE.matcher(r.type()).matches() || r.id() == null || r.id().isBlank()) {
            throw new PlatformException.Invalid("Document " + what + " needs an upper-case type (e.g. FI_DOC) and an id.");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Link> flow(DocumentRef start, int maxLinks) {
        check(start, "start");
        int cap = Math.max(1, Math.min(maxLinks, 500));
        Set<DocumentRef> seen = new LinkedHashSet<>();
        Set<Link> out = new LinkedHashSet<>();
        Deque<DocumentRef> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty() && out.size() < cap) {
            DocumentRef cur = queue.poll();
            for (Link l : store.touching(cur)) {
                if (out.size() >= cap) break;
                out.add(l);
                for (DocumentRef r : List.of(l.source(), l.target())) if (seen.add(r)) queue.add(r);
            }
        }
        return new ArrayList<>(out);
    }
}
