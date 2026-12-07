package com.alphaxine.alphavyne.platform.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryDocumentLinkStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class DocumentLinkServiceTest {
    private final InMemoryDocumentLinkStore store = new InMemoryDocumentLinkStore();
    private final DocumentLinkService svc = new DocumentLinkService(store, java.time.Clock.fixed(Instant.parse("2026-11-19T10:00:00Z"), ZoneOffset.UTC));

    private static DocumentRef r(String t, String id) { return new DocumentRef(t, id); }

    @Test void flowWalksBothDirectionsAcrossTheWholeChain() {
        svc.link(r("MM_PO", "1"), r("MM_GR", "2"), DocumentLinks.Kind.FOLLOW_ON, "1000", "u");
        svc.link(r("MM_GR", "2"), r("FI_DOC", "1000:JV/1"), DocumentLinks.Kind.FOLLOW_ON, "1000", "u");
        svc.link(r("FI_DOC", "1000:JV/1"), r("FI_DOC", "1000:RV/1"), DocumentLinks.Kind.REVERSAL, "1000", "u");
        assertEquals(3, svc.flow(r("FI_DOC", "1000:JV/1"), 50).size());     // from the middle
        assertEquals(3, svc.flow(r("MM_PO", "1"), 50).size());              // from the start
        assertEquals(3, svc.flow(r("FI_DOC", "1000:RV/1"), 50).size());     // from the end
        assertEquals(0, svc.flow(r("MM_PO", "unknown"), 50).size());
    }

    @Test void linkingTwiceIsHarmlessAndFlowIsCapped() {
        svc.link(r("A_X", "1"), r("B_Y", "1"), DocumentLinks.Kind.FOLLOW_ON, "1000", "u");
        svc.link(r("A_X", "1"), r("B_Y", "1"), DocumentLinks.Kind.FOLLOW_ON, "1000", "u");
        assertEquals(1, store.all().size());
        for (int i = 0; i < 20; i++) svc.link(r("A_X", "1"), r("C_Z", "" + i), DocumentLinks.Kind.REFERENCE, "1000", "u");
        assertEquals(5, svc.flow(r("A_X", "1"), 5).size());
    }

    @Test void invalidReferencesAreRejected() {
        assertThrows(PlatformException.Invalid.class, () -> svc.link(r("lower", "1"), r("B_Y", "1"), DocumentLinks.Kind.FOLLOW_ON, "1000", "u"));
        assertThrows(PlatformException.Invalid.class, () -> svc.link(r("A_X", ""), r("B_Y", "1"), DocumentLinks.Kind.FOLLOW_ON, "1000", "u"));
        assertThrows(PlatformException.Invalid.class, () -> svc.link(r("A_X", "1"), r("A_X", "1"), DocumentLinks.Kind.FOLLOW_ON, "1000", "u"));
        assertThrows(PlatformException.Invalid.class, () -> svc.link(r("A_X", "1"), r("B_Y", "1"), null, "1000", "u"));
        assertTrue(store.all().isEmpty());
    }
}
